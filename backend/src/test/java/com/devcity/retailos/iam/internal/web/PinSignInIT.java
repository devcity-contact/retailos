package com.devcity.retailos.iam.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.WebIntegrationTest;
import com.devcity.retailos.iam.internal.service.AccessTokens;
import com.devcity.retailos.iam.internal.service.PasswordHasher;
import com.devcity.retailos.testdata.TestShop;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * DEVC-04 over HTTP, with the application logged in as {@code retailos_app}: staff signing in with
 * their PIN on an enrolled register, with the register's own token.
 */
class PinSignInIT extends WebIntegrationTest {

  static final JsonMapper JSON = JsonMapper.builder().build();
  static final AtomicInteger ADDRESSES = new AtomicInteger();
  static final String PIN = "4831";

  @Autowired AccessTokens tokens;
  @Autowired PasswordHasher hasher;

  TestShop shop;
  UUID colombo;
  UUID device;
  String register;
  UUID sachini;
  UUID kumari;

  @BeforeEach
  void anEnrolledRegisterAndItsStaff() {
    shop = TestShop.create(WebIntegrationTest.owner, "PIN shop " + UUID.randomUUID(), "CMB01");
    colombo = shop.branch();
    UUID kandy = shop.branch("KDY01");
    device =
        WebIntegrationTest.owner
            .sql(
                "insert into device (tenant_id, register_id, platform, public_key)"
                    + " values (:t, :r, 'WINDOWS', 'key') returning id")
            .param("t", shop.tenant())
            .param("r", shop.register())
            .query(UUID.class)
            .single();
    register = tokens.issueForDevice(shop.tenant(), colombo, device).value();
    UUID till = shop.role("Till", "sale.create");
    sachini = withPin(shop.user("Sachini"), till, colombo);
    kumari = withPin(shop.user("Kumari"), till, kandy);
  }

  UUID withPin(UUID user, UUID role, UUID branch) {
    shop.grant(user, role, branch);
    WebIntegrationTest.owner
        .sql("update app_user set pin_hash = :h where id = :id")
        .param("h", hasher.hash(PIN))
        .param("id", user)
        .update();
    return user;
  }

  @Test
  void aCashierSignsInWithTheirPinAndGetsATokenBoundToTheRegister() throws Exception {
    HttpResponse<String> response = pin(register, sachini, PIN);

    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    JsonNode signedIn = JSON.readTree(response.body());
    assertThat(signedIn.get("fullName").asString()).isEqualTo("Sachini");
    JsonNode claims = claims(signedIn.get("accessToken").asString());
    assertThat(claims.get("sub").asString()).isEqualTo(sachini.toString());
    assertThat(claims.get("did").asString()).isEqualTo(device.toString());
    assertThat(claims.get("bid").asString()).isEqualTo(colombo.toString());
    assertThat(claims.get("roles")).hasSize(1);
    // Their token works with the register's X-Device-Id.
    assertThat(get("/api/v1/permissions", signedIn.get("accessToken").asString()).statusCode())
        .isEqualTo(200);
  }

  @Test
  void aWrongPinIsRefusedAndFiveLockTheRegister() throws Exception {
    assertThat(problem(pin(register, sachini, "9999"), 401)).isEqualTo("AUTH-010");
    for (int i = 0; i < 4; i++) {
      pin(register, sachini, "9999");
    }

    HttpResponse<String> locked = pin(register, sachini, PIN);
    assertThat(locked.statusCode()).isEqualTo(429);
    assertThat(locked.headers().firstValue("Retry-After")).isPresent();
  }

  @Test
  void someoneFromAnotherBranchOrShopCantSignInHere() throws Exception {
    assertThat(problem(pin(register, kumari, PIN), 403)).isEqualTo("AUTH-014");
    UUID stranger =
        TestShop.create(WebIntegrationTest.owner, "Other PIN shop " + UUID.randomUUID(), "GAL01")
            .user("Stranger");
    assertThat(problem(pin(register, stranger, PIN), 401)).isEqualTo("AUTH-010");
  }

  @Test
  void onlyARegistersOwnTokenMayAsk() throws Exception {
    String person =
        tokens
            .issue(
                new AccessTokens.Subject(
                    sachini, shop.tenant(), colombo, device, List.of(), version(sachini)))
            .value();

    assertThat(pin(person, sachini, PIN).statusCode()).isEqualTo(403);
  }

  @Test
  void signingInAndWrongPinsAreAuditedWithTheDevice() throws Exception {
    pin(register, sachini, "9999");
    pin(register, sachini, PIN);

    assertThat(
            WebIntegrationTest.owner
                .sql(
                    "select action || ' ' || actor_id || ' ' || device_id from audit_log"
                        + " where tenant_id = :t order by seq")
                .param("t", shop.tenant())
                .query(String.class)
                .list())
        .containsExactly(
            "pin.failed " + sachini + " " + device, "sign_in.succeeded " + sachini + " " + device);
  }

  @Test
  void theRegisterListsWhoCanSignInHereWithAPin() throws Exception {
    // Not listed: no PIN yet, deactivated, or only at another branch (Kumari, at Kandy).
    shop.grant(shop.user("Nimal"), shop.role("Stock", "stock.receive"), colombo);
    UUID gone = withPin(shop.user("Ruwan"), shop.role("Old", "sale.create"), colombo);
    WebIntegrationTest.owner
        .sql("update app_user set active = false where id = :id")
        .param("id", gone)
        .update();
    // Listed for every branch, with each of their roles here.
    UUID dilani = withPin(shop.user("Dilani"), shop.role("Manager", "report.view"), null);
    shop.grant(dilani, shop.role("Supervisor", "sale.void_open"), colombo);

    HttpResponse<String> response = get("/api/v1/auth/pin/staff", register);

    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    assertThat(response.headers().firstValue("Cache-Control"))
        .hasValueSatisfying(value -> assertThat(value).contains("no-store"));
    JsonNode people = JSON.readTree(response.body());
    assertThat(people).hasSize(2);
    assertThat(people.get(0).get("userId").asString()).isEqualTo(dilani.toString());
    assertThat(people.get(0).get("fullName").asString()).isEqualTo("Dilani");
    assertThat(people.get(0).get("roles").toString()).isEqualTo("[\"Manager\",\"Supervisor\"]");
    assertThat(people.get(1).get("fullName").asString()).isEqualTo("Sachini");
    assertThat(response.body()).doesNotContain("pin").doesNotContain("Kumari");
  }

  @Test
  void onlyARegistersOwnTokenMayListItsStaff() throws Exception {
    String person =
        tokens
            .issue(
                new AccessTokens.Subject(
                    sachini, shop.tenant(), colombo, device, List.of(), version(sachini)))
            .value();

    assertThat(get("/api/v1/auth/pin/staff", person).statusCode()).isEqualTo(403);
  }

  // ---- Helpers --------------------------------------------------------------------------------

  int version(UUID user) {
    return WebIntegrationTest.owner
        .sql("select token_version from app_user where id = :id")
        .param("id", user)
        .query(Integer.class)
        .single();
  }

  static JsonNode claims(String jwt) {
    return JSON.readTree(
        new String(Base64.getUrlDecoder().decode(jwt.split("\\.")[1]), StandardCharsets.UTF_8));
  }

  static String problem(HttpResponse<String> response, int status) {
    assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
    return JSON.readTree(response.body()).get("code").asString();
  }

  HttpResponse<String> pin(String token, UUID user, String pin) throws Exception {
    int n = ADDRESSES.incrementAndGet();
    HttpRequest request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/auth/pin"))
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer " + token)
            .header("X-Device-Id", device.toString())
            .header("X-Forwarded-For", "198.19." + (n / 250) + "." + (n % 250 + 1))
            .POST(
                HttpRequest.BodyPublishers.ofString(
                    "{\"userId\":\"" + user + "\",\"pin\":\"" + pin + "\"}"))
            .build();
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
  }

  HttpResponse<String> get(String path, String token) throws Exception {
    HttpRequest request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Accept", "application/json")
            .header("Authorization", "Bearer " + token)
            .header("X-Device-Id", device.toString())
            .GET()
            .build();
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
  }
}
