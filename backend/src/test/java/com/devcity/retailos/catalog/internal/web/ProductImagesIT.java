package com.devcity.retailos.catalog.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.WebIntegrationTest;
import com.devcity.retailos.testdata.SeaweedFs;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * CATL-08 over HTTP, with real file storage: a product's photo is checked, scaled down to fit 1024
 * pixels and stored under the shop; the product brings a 5-minute link to it; a new photo or a
 * removal takes the old file away; audited; changed only with catalog.edit.
 */
class ProductImagesIT extends CatalogWebTest {

  @DynamicPropertySource
  static void storage(DynamicPropertyRegistry registry) {
    SeaweedFs.register(registry);
  }

  String product;

  @BeforeEach
  void setUp() throws Exception {
    aShop();
    product =
        json(
                send(
                    "POST",
                    "/api/v1/products",
                    manager,
                    ("{\"name\":\"Panadol\",\"categoryId\":\"%s\",\"taxRateId\":\"%s\",\"batchTracked\":false,"
                         + "\"sku\":{\"skuCode\":\"PAN-500\",\"baseUnitId\":\"%s\"}}")
                        .formatted(shop.category(), shop.taxRate(), shop.unit()),
                    null),
                201)
            .get("id")
            .asString();
  }

  static byte[] image(String format, int width, int height, Color color) throws Exception {
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = image.createGraphics();
    g.setColor(color);
    g.fillRect(0, 0, width, height);
    g.dispose();
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(image, format, out);
    return out.toByteArray();
  }

  HttpResponse<String> upload(String token, byte[] content) throws Exception {
    String boundary = "----retailos" + UUID.randomUUID();
    ByteArrayOutputStream body = new ByteArrayOutputStream();
    body.write(
        ("--"
                + boundary
                + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"photo\""
                + "\r\nContent-Type: application/octet-stream\r\n\r\n")
            .getBytes(StandardCharsets.UTF_8));
    body.write(content);
    body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
    HttpRequest request =
        HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/api/v1/products/" + product + "/image"))
            .header("Accept", "application/json")
            .header("Authorization", "Bearer " + token)
            .header("Content-Type", "multipart/form-data; boundary=" + boundary)
            .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
            .build();
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
  }

  static HttpResponse<byte[]> open(String url) throws Exception {
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(
          HttpRequest.newBuilder(URI.create(url)).build(), HttpResponse.BodyHandlers.ofByteArray());
    }
  }

  JsonNode read(String token) throws Exception {
    return json(send("GET", "/api/v1/products/" + product, token, null, null), 200);
  }

  int audited(String action) {
    return WebIntegrationTest.owner
        .sql("select count(*) from audit_log where tenant_id = :t and action = :a")
        .param("t", shop.tenant())
        .param("a", action)
        .query(Integer.class)
        .single();
  }

  @Test
  void aPhotoIsScaledDownStoredAndShownWithTheProduct() throws Exception {
    long before = read(manager).get("version").asLong();

    JsonNode uploaded = json(upload(manager, image("jpg", 2000, 1500, Color.BLUE)), 200);
    JsonNode read = read(pricer);
    HttpResponse<byte[]> opened = open(read.get("image").get("url").asString());

    assertThat(uploaded.get("contentType").asString()).isEqualTo("image/jpeg");
    assertThat(read.get("image").get("sha256").asString())
        .isEqualTo(uploaded.get("sha256").asString());
    assertThat(read.get("version").asLong()).isGreaterThan(before);
    assertThat(read.get("image").get("url").asString())
        .contains("/" + SeaweedFs.BUCKET + "/tenants/" + shop.tenant() + "/products/" + product)
        .contains("X-Amz-Expires=300");
    assertThat(opened.statusCode()).isEqualTo(200);
    BufferedImage stored = ImageIO.read(new ByteArrayInputStream(opened.body()));
    assertThat(stored.getWidth()).isEqualTo(1024);
    assertThat(stored.getHeight()).isEqualTo(768);
    assertThat(opened.body().length).isEqualTo(uploaded.get("sizeBytes").asInt());
    assertThat(audited("product.image_changed")).isOne();
  }

  @Test
  void aNewPhotoReplacesTheOldOneAndARemovalTakesItAway() throws Exception {
    json(upload(manager, image("png", 40, 40, Color.RED)), 200);
    String first = read(manager).get("image").get("url").asString();

    json(upload(manager, image("png", 40, 40, Color.GREEN)), 200);
    String second = read(manager).get("image").get("url").asString();

    assertThat(open(first).statusCode()).isEqualTo(404);
    assertThat(open(second).statusCode()).isEqualTo(200);

    assertThat(
            send("DELETE", "/api/v1/products/" + product + "/image", manager, null, null)
                .statusCode())
        .isEqualTo(204);
    assertThat(read(manager).get("image").isNull()).isTrue();
    assertThat(open(second).statusCode()).isEqualTo(404);
    assertThat(
            send("DELETE", "/api/v1/products/" + product + "/image", manager, null, null)
                .statusCode())
        .isEqualTo(204);
    assertThat(audited("product.image_changed")).isEqualTo(2);
    assertThat(audited("product.image_removed")).isOne();
  }

  @Test
  void onlyAPngOrJpegOfAtMost5MbAnd4000PixelsIsTaken() throws Exception {
    byte[] svg =
        "<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>"
            .getBytes(StandardCharsets.UTF_8);
    byte[] wide = image("png", 4001, 10, Color.GRAY);
    byte[] heavy = Arrays.copyOf(image("png", 10, 10, Color.GRAY), 5 * 1024 * 1024 + 1);

    assertThat(fieldCode(json(upload(manager, svg), 400))).isEqualTo("file IMAGE_TYPE");
    assertThat(fieldCode(json(upload(manager, wide), 400))).isEqualTo("file TOO_BIG");
    assertThat(fieldCode(json(upload(manager, heavy), 400))).isEqualTo("file TOO_BIG");
    assertThat(fieldCode(json(upload(manager, new byte[0]), 400))).isEqualTo("file REQUIRED");
    assertThat(read(manager).get("image").isNull()).isTrue();
    assertThat(audited("product.image_changed")).isZero();
  }

  @Test
  void onlyCatalogEditorsChangeAPhoto() throws Exception {
    String receiver = tokenFor(person(shop.branch(), "stock.receive"));
    byte[] png = image("png", 10, 10, Color.GRAY);
    for (String token : new String[] {cashier, pricer, receiver}) {
      assertThat(upload(token, png).statusCode()).isEqualTo(403);
      assertThat(
              send("DELETE", "/api/v1/products/" + product + "/image", token, null, null)
                  .statusCode())
          .isEqualTo(403);
    }
    product = UUID.randomUUID().toString();
    assertThat(upload(manager, png).statusCode()).isEqualTo(404);
  }
}
