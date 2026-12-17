package com.devcity.retailos.devices.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.WebIntegrationTest;
import com.devcity.retailos.iam.internal.service.AccessTokens;
import com.devcity.retailos.testdata.TestShop;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.json.JsonMapper;

/**
 * DEVC-06 over HTTP, with the application logged in as {@code retailos_app}: a device manager locks
 * and unlocks a register's device; a lock takes effect at the device's next request.
 */
class DeviceLockIT extends WebIntegrationTest {

  static final JsonMapper JSON = JsonMapper.builder().build();
  static final AtomicInteger ADDRESSES = new AtomicInteger();

  @Autowired AccessTokens tokens;

  TestShop shop;
  UUID colombo;
  UUID device;
  String lead;
  String kandyLead;
  String cashier;
  String register;
  String sachiniOnTheRegister;

  @BeforeEach
  void aRegisterWithItsDeviceInUse() {
    shop = TestShop.create(WebIntegrationTest.owner, "Lock shop " + UUID.randomUUID(), "CMB01");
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
    lead = tokenFor(person(colombo, "device.manage"), null);
    kandyLead = tokenFor(person(kandy, "device.manage"), null);
    cashier = tokenFor(person(colombo, "sale.create"), null);
    register = tokens.issueForDevice(shop.tenant(), colombo, device).value();
    sachiniOnTheRegister = tokenFor(person(colombo, "sale.create"), device);
  }

  @Test
  void aLockedDeviceIsRefusedAtItsNextRequestAndWorksAgainOnceUnlocked() throws Exception {
    assertThat(onTheRegister(sachiniOnTheRegister).statusCode()).isEqualTo(200);

    HttpResponse<String> locked = post("lock", lead, "{\"reason\":\"Tablet stolen\"}");

    assertThat(locked.statusCode()).as(locked.body()).isEqualTo(204);
    assertThat(status()).isEqualTo("LOCKED");
    // Both the person signed in on it and the register's own token stop at once.
    assertThat(code(onTheRegister(sachiniOnTheRegister), 403)).isEqualTo("DEV-002");
    assertThat(code(pinSignIn(), 403)).isEqualTo("DEV-002");

    HttpResponse<String> unlocked = post("unlock", lead, "{\"reason\":\"Found it\"}");

    assertThat(unlocked.statusCode()).as(unlocked.body()).isEqualTo(204);
    assertThat(status()).isEqualTo("ACTIVE");
    assertThat(onTheRegister(sachiniOnTheRegister).statusCode()).isEqualTo(200);
  }

  @Test
  void bothAreAuditedWithTheReasonAndRepeatingChangesNothing() throws Exception {
    post("lock", lead, "{\"reason\":\"Tablet stolen\"}");
    post("lock", lead, "{\"reason\":\"Again\"}");
    post("unlock", lead, "{\"reason\":\"Found it\"}");
    post("unlock", lead, "{\"reason\":\"Again\"}");

    assertThat(
            WebIntegrationTest.owner
                .sql(
                    "select action || ' ' || entity_id || ' ' || reason || ' '"
                        + " || (before->>'status') || '>' || (after->>'status')"
                        + " from audit_log where tenant_id = :t and entity = 'device' order by seq")
                .param("t", shop.tenant())
                .query(String.class)
                .list())
        .containsExactly(
            "device.locked " + device + " Tablet stolen ACTIVE>LOCKED",
            "device.unlocked " + device + " Found it LOCKED>ACTIVE");
  }

  @Test
  void aRetiredDeviceStaysRetired() throws Exception {
    WebIntegrationTest.owner
        .sql("update device set status = 'RETIRED' where id = :id")
        .param("id", device)
        .update();

    assertThat(post("lock", lead, "{\"reason\":\"Stolen\"}").statusCode()).isEqualTo(204);
    assertThat(code(post("unlock", lead, "{\"reason\":\"Back\"}"), 409)).isEqualTo("DEV-003");
    assertThat(status()).isEqualTo("RETIRED");
  }

  @Test
  void onlySomeoneWhoManagesDevicesAtItsBranchMayLockIt() throws Exception {
    assertThat(code(post("lock", cashier, "{\"reason\":\"Stolen\"}"), 403)).isEqualTo("AUTH-003");
    assertThat(code(post("lock", kandyLead, "{\"reason\":\"Stolen\"}"), 403)).isEqualTo("AUTH-003");
    assertThat(code(post("lock", lead, "{\"reason\":\" \"}"), 400)).isEqualTo("VAL-001");
    assertThat(post("lock", lead, "{\"reason\":\"Stolen\"}", UUID.randomUUID()).statusCode())
        .isEqualTo(404);
    assertThat(status()).isEqualTo("ACTIVE");
  }

  // ---- Helpers --------------------------------------------------------------------------------

  UUID person(UUID branch, String... permissions) {
    UUID user = shop.user("Person " + UUID.randomUUID());
    shop.grant(user, shop.role("Role " + UUID.randomUUID(), permissions), branch);
    return user;
  }

  String tokenFor(UUID user, UUID onDevice) {
    int version =
        WebIntegrationTest.owner
            .sql("select token_version from app_user where id = :id")
            .param("id", user)
            .query(Integer.class)
            .single();
    return tokens
        .issue(
            new AccessTokens.Subject(
                user,
                shop.tenant(),
                onDevice == null ? null : colombo,
                onDevice,
                List.of(),
                version))
        .value();
  }

  String status() {
    return WebIntegrationTest.owner
        .sql("select status from device where id = :id")
        .param("id", device)
        .query(String.class)
        .single();
  }

  static String code(HttpResponse<String> response, int status) {
    assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
    return JSON.readTree(response.body()).get("code").asString();
  }

  HttpResponse<String> post(String action, String token, String body) throws Exception {
    return post(action, token, body, device);
  }

  HttpResponse<String> post(String action, String token, String body, UUID which) throws Exception {
    return send(
        HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/api/v1/devices/" + which + "/" + action))
            .header("Authorization", "Bearer " + token)
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body)));
  }

  HttpResponse<String> onTheRegister(String token) throws Exception {
    return send(
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/permissions"))
            .header("Authorization", "Bearer " + token)
            .header("X-Device-Id", device.toString())
            .GET());
  }

  HttpResponse<String> pinSignIn() throws Exception {
    return send(
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/auth/pin"))
            .header("Authorization", "Bearer " + register)
            .header("X-Device-Id", device.toString())
            .header("Content-Type", "application/json")
            .POST(
                HttpRequest.BodyPublishers.ofString(
                    "{\"userId\":\"" + UUID.randomUUID() + "\",\"pin\":\"4831\"}")));
  }

  HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
    int n = ADDRESSES.incrementAndGet();
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(
          request
              .header("Accept", "application/json")
              .header("X-Forwarded-For", "198.21." + (n / 250) + "." + (n % 250 + 1))
              .build(),
          HttpResponse.BodyHandlers.ofString());
    }
  }
}
