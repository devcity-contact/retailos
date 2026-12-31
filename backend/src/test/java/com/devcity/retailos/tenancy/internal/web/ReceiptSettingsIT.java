package com.devcity.retailos.tenancy.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.WebIntegrationTest;
import com.devcity.retailos.iam.Permission;
import com.devcity.retailos.iam.internal.service.AccessTokens;
import com.devcity.retailos.testdata.TestShop;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * BIZ-03 over HTTP, with the application logged in as {@code retailos_app}: receipt settings with
 * their defaults until an owner saves, and the business logo, a PNG or JPEG of at most 500 KB,
 * re-encoded and kept in the database. Anyone signed in to the shop reads both; only someone with
 * {@code tenant.settings} in every branch changes them, audited.
 */
class ReceiptSettingsIT extends WebIntegrationTest {

  static final JsonMapper JSON = JsonMapper.builder().build();
  static final String SETTINGS =
      """
      {"headerLine1":"CITY PHARMACY & MART","headerLine2":" No. 12, Galle Road ","phone":"",
       "returnPolicy":"Returns within 14 days","footer":"Thank you! Come again",
       "printLogo":true,"printCashier":false,"printVatBreakdown":true,"printBarcode":true,
       "printQr":true,"languages":"EN_SI","paperWidth":"58","taxInvoicePaper":"80"}
      """;

  @Autowired AccessTokens tokens;

  TestShop shop;
  String owner;
  String branchOwner;
  String cashier;

  @BeforeEach
  void aShop() {
    shop = TestShop.create(WebIntegrationTest.owner, "Receipt shop " + UUID.randomUUID(), "CMB01");
    owner =
        tokenFor(
            person(
                null,
                Arrays.stream(Permission.values()).map(Permission::key).toArray(String[]::new)));
    branchOwner = tokenFor(person(shop.branch(), "tenant.settings"));
    cashier = tokenFor(person(null, "sale.create"));
  }

  // ---- Settings -------------------------------------------------------------------------------

  @Test
  void aShopHasTheDefaultsUntilAnOwnerSavesItsSettings() throws Exception {
    HttpResponse<String> defaults = send("GET", "/api/v1/tenant/settings", cashier, null, null);

    JsonNode before = json(defaults, 200);
    assertThat(before.get("languages").asString()).isEqualTo("EN");
    assertThat(before.get("paperWidth").asString()).isEqualTo("80");
    assertThat(before.get("printQr").asBoolean()).isFalse();
    assertThat(defaults.headers().firstValue("ETag")).hasValue("\"0\"");

    HttpResponse<String> saved = send("PUT", "/api/v1/tenant/settings", owner, SETTINGS, "\"0\"");

    JsonNode after = json(saved, 200);
    assertThat(after.get("headerLine2").asString()).isEqualTo("No. 12, Galle Road");
    assertThat(after.path("phone").asString(null)).as("blank is nothing").isNull();
    assertThat(after.get("languages").asString()).isEqualTo("EN_SI");
    assertThat(after.get("paperWidth").asString()).isEqualTo("58");
    assertThat(after.get("printCashier").asBoolean()).isFalse();
    assertThat(saved.headers().firstValue("ETag")).hasValue("\"1\"");
    assertThat(send("PUT", "/api/v1/tenant/settings", owner, SETTINGS, "\"0\"").statusCode())
        .as("the first save again")
        .isEqualTo(412);
    HttpResponse<String> again = send("PUT", "/api/v1/tenant/settings", owner, SETTINGS, "\"1\"");
    assertThat(again.headers().firstValue("ETag")).hasValue("\"2\"");
    assertThat(send("PUT", "/api/v1/tenant/settings", owner, SETTINGS, null).statusCode())
        .isEqualTo(428);
    assertThat(audited("receipt_settings.changed")).isEqualTo(2);
  }

  @Test
  void aCashierOrSomeoneWithSettingsInOneBranchCantChangeThem() throws Exception {
    assertThat(send("PUT", "/api/v1/tenant/settings", cashier, SETTINGS, "\"0\"").statusCode())
        .isEqualTo(403);
    assertThat(send("PUT", "/api/v1/tenant/settings", branchOwner, SETTINGS, "\"0\"").statusCode())
        .isEqualTo(403);
  }

  @Test
  void settingsAreCheckedLineByLine() throws Exception {
    String longLine = SETTINGS.replace("Thank you! Come again", "x".repeat(43));
    String french = SETTINGS.replace("EN_SI", "FR");
    String wide = SETTINGS.replace("\"58\"", "\"70\"");
    String missing = SETTINGS.replace("\"printLogo\":true,", "");

    assertThat(field(send("PUT", "/api/v1/tenant/settings", owner, longLine, "\"0\"")))
        .isEqualTo("footer");
    assertThat(field(send("PUT", "/api/v1/tenant/settings", owner, french, "\"0\"")))
        .isEqualTo("languages");
    assertThat(field(send("PUT", "/api/v1/tenant/settings", owner, wide, "\"0\"")))
        .isEqualTo("paperWidth");
    assertThat(field(send("PUT", "/api/v1/tenant/settings", owner, missing, "\"0\"")))
        .isEqualTo("printLogo");
  }

  // ---- Logo -----------------------------------------------------------------------------------

  @Test
  void anOwnerUploadsALogoAndAnyoneSignedInFetchesIt() throws Exception {
    assertThat(fetch("/api/v1/tenant/logo", cashier, null).statusCode())
        .as("no logo yet")
        .isEqualTo(404);
    // Something hidden after the image: re-encoding keeps only the pixels.
    byte[] png = withTrailer(image("png", 240, 80));

    JsonNode uploaded = json(upload(owner, "logo.png", png), 200);

    String url = uploaded.get("logoUrl").asString();
    assertThat(url).startsWith("/api/v1/tenant/logo?v=");
    assertThat(uploaded.get("contentType").asString()).isEqualTo("image/png");
    HttpResponse<byte[]> fetched = fetch(url, cashier, null);
    assertThat(fetched.statusCode()).isEqualTo(200);
    assertThat(new String(fetched.body(), StandardCharsets.ISO_8859_1)).doesNotContain("hidden");
    assertThat(ImageIO.read(new ByteArrayInputStream(fetched.body())).getWidth()).isEqualTo(240);
    assertThat(fetched.headers().firstValue("Content-Type")).hasValue("image/png");
    assertThat(fetched.headers().firstValue("X-Content-Type-Options")).hasValue("nosniff");
    String etag = fetched.headers().firstValue("ETag").orElseThrow();
    assertThat(fetch(url, cashier, etag).statusCode()).isEqualTo(304);
    JsonNode profile = json(send("GET", "/api/v1/tenant", cashier, null, null), 200);
    assertThat(profile.get("logoUrl").asString()).isEqualTo(url);

    byte[] jpeg = withTrailer(image("jpg", 240, 80));
    JsonNode replaced = json(upload(owner, "logo.jpg", jpeg), 200);
    assertThat(replaced.get("logoUrl").asString()).isNotEqualTo(url);
    HttpResponse<byte[]> now = fetch("/api/v1/tenant/logo", cashier, null);
    assertThat(now.headers().firstValue("Content-Type")).hasValue("image/jpeg");
    assertThat(new String(now.body(), StandardCharsets.ISO_8859_1)).doesNotContain("hidden");
    assertThat(ImageIO.read(new ByteArrayInputStream(now.body())).getHeight()).isEqualTo(80);
    assertThat(audited("tenant.logo_changed")).isEqualTo(2);
  }

  @Test
  void aLogoIsAPngOrJpegOfAtMost500Kb() throws Exception {
    byte[] svg =
        "<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>"
            .getBytes(StandardCharsets.UTF_8);
    byte[] big = Arrays.copyOf(image("png", 10, 10), 600 * 1024);
    // Over the 6 MB upload limit, and within the 8 MB Tomcat reads and drops to answer 413.
    byte[] huge = new byte[7 * 1024 * 1024];

    JsonNode notAnImage = json(upload(owner, "logo.png", svg), 400);
    assertThat(notAnImage.get("errors").get(0).get("code").asString()).isEqualTo("IMAGE_TYPE");
    JsonNode tooBig = json(upload(owner, "logo.png", big), 400);
    assertThat(tooBig.get("errors").get(0).get("code").asString()).isEqualTo("TOO_BIG");
    assertThat(upload(owner, "logo.png", huge).statusCode()).isEqualTo(413);
    assertThat(upload(cashier, "logo.png", image("png", 10, 10)).statusCode()).isEqualTo(403);
    assertThat(upload(branchOwner, "logo.png", image("png", 10, 10)).statusCode()).isEqualTo(403);
    assertThat(audited("tenant.logo_changed")).isZero();
  }

  // ---- Helpers --------------------------------------------------------------------------------

  static byte[] image(String format, int width, int height) throws Exception {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), format, out);
    return out.toByteArray();
  }

  static byte[] withTrailer(byte[] image) {
    byte[] trailer = "hidden after the image".getBytes(StandardCharsets.UTF_8);
    byte[] both = Arrays.copyOf(image, image.length + trailer.length);
    System.arraycopy(trailer, 0, both, image.length, trailer.length);
    return both;
  }

  int audited(String action) {
    return WebIntegrationTest.owner
        .sql("select count(*) from audit_log where tenant_id = :t and action = :a")
        .param("t", shop.tenant())
        .param("a", action)
        .query(Integer.class)
        .single();
  }

  static String field(HttpResponse<String> response) {
    return json(response, 400).get("errors").get(0).get("field").asString();
  }

  static JsonNode json(HttpResponse<String> response, int status) {
    assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
    return JSON.readTree(response.body());
  }

  UUID person(UUID branch, String... permissions) {
    UUID user = shop.user("Person " + UUID.randomUUID());
    shop.grant(user, shop.role("Role " + UUID.randomUUID(), permissions), branch);
    return user;
  }

  String tokenFor(UUID user) {
    int version =
        WebIntegrationTest.owner
            .sql("select token_version from app_user where id = :id")
            .param("id", user)
            .query(Integer.class)
            .single();
    return tokens
        .issue(new AccessTokens.Subject(user, shop.tenant(), null, null, List.of(), version))
        .value();
  }

  HttpResponse<String> upload(String token, String filename, byte[] content) throws Exception {
    String boundary = "----retailos" + UUID.randomUUID();
    ByteArrayOutputStream body = new ByteArrayOutputStream();
    body.write(
        ("--"
                + boundary
                + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\""
                + filename
                + "\"\r\nContent-Type: application/octet-stream\r\n\r\n")
            .getBytes(StandardCharsets.UTF_8));
    body.write(content);
    body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
    HttpRequest request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/tenant/logo"))
            .header("Accept", "application/json")
            .header("Authorization", "Bearer " + token)
            .header("Content-Type", "multipart/form-data; boundary=" + boundary)
            .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
            .build();
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
  }

  HttpResponse<byte[]> fetch(String path, String token, String ifNoneMatch) throws Exception {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Accept", "image/png, image/jpeg")
            .header("Authorization", "Bearer " + token)
            .GET();
    if (ifNoneMatch != null) {
      request.header("If-None-Match", ifNoneMatch);
    }
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
    }
  }

  HttpResponse<String> send(String method, String path, String token, String body, String ifMatch)
      throws Exception {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Accept", "application/json")
            .header("Authorization", "Bearer " + token)
            .method(
                method,
                body == null
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(body));
    if (body != null) {
      request.header("Content-Type", "application/json");
    }
    if (ifMatch != null) {
      request.header("If-Match", ifMatch);
    }
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
  }
}
