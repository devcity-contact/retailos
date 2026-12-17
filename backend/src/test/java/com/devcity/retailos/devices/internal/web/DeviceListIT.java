package com.devcity.retailos.devices.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.WebIntegrationTest;
import com.devcity.retailos.iam.internal.service.AccessTokens;
import com.devcity.retailos.testdata.TestShop;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * DEVC-08 over HTTP, with the application logged in as {@code retailos_app}: the shop's devices,
 * how each is doing, and who sees which.
 */
class DeviceListIT extends WebIntegrationTest {

  static final JsonMapper JSON = JsonMapper.builder().build();

  @Autowired AccessTokens tokens;

  TestShop shop;
  UUID colombo;
  UUID kandy;
  UUID frontTill;
  UUID frontDevice;
  UUID kandyDevice;
  UUID retired;
  String everywhere;
  String colomboLead;
  String cashier;

  @BeforeEach
  void aShopWithDevicesInTwoBranches() {
    shop = TestShop.create(WebIntegrationTest.owner, "Device shop " + UUID.randomUUID(), "CMB01");
    colombo = shop.branch();
    kandy = shop.branch("KDY01");
    frontTill = shop.register();
    WebIntegrationTest.owner
        .sql("update register set name = 'Front till' where id = :r")
        .param("r", frontTill)
        .update();
    UUID kandyTill = register(kandy, "R01", false);
    UUID oldTill = register(colombo, "R09", true);

    retired = device(frontTill, "RETIRED", "1.5.0", "now() - interval '30 days'");
    frontDevice = device(frontTill, "ACTIVE", "1.6.0", "now()");
    kandyDevice = device(kandyTill, "LOCKED", "1.6.0", "now() - interval '2 days'");
    device(oldTill, "ACTIVE", "1.6.0", "now()");
    // The front till's clock is 10 minutes ahead and one item is stuck; its older beat is ignored.
    heartbeat(frontDevice, "now() - interval '2 minutes'", 9, 0, 0);
    heartbeat(frontDevice, "now() - interval '1 minute'", 2, 1, 600_000);
    // Kandy went quiet two days ago with three sales unsent.
    heartbeat(kandyDevice, "now() - interval '2 days'", 3, 0, 0);

    everywhere = tokenFor(person(null, "device.manage"));
    colomboLead = tokenFor(person(colombo, "device.manage"));
    cashier = tokenFor(person(colombo, "sale.create"));
  }

  @Test
  void theListShowsEachDeviceWithItsLastHeartbeatAndWhyItNeedsHelp() throws Exception {
    HttpResponse<String> response = get("/api/v1/devices", everywhere);

    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    JsonNode list = JSON.readTree(response.body());
    assertThat(ids(list)).containsExactly(frontDevice.toString(), kandyDevice.toString());

    JsonNode front = list.get(0);
    assertThat(front.get("registerCode").asString()).isEqualTo("CMB01-R01");
    assertThat(front.get("registerName").asString()).isEqualTo("Front till");
    assertThat(front.get("branchId").asString()).isEqualTo(colombo.toString());
    assertThat(front.get("status").asString()).isEqualTo("ACTIVE");
    assertThat(front.get("appVersion").asString()).isEqualTo("1.6.0");
    assertThat(front.get("online").asBoolean()).isTrue();
    assertThat(front.get("lastHeartbeat").get("queueDepth").asInt()).isEqualTo(2);
    assertThat(front.get("lastHeartbeat").get("clockSkewMs").asLong()).isEqualTo(600_000L);
    assertThat(texts(front.get("attention"))).containsExactly("BLOCKED_ITEMS", "CLOCK_OFF");

    JsonNode kandyOne = list.get(1);
    assertThat(kandyOne.get("registerCode").asString()).isEqualTo("KDY01-R01");
    assertThat(kandyOne.get("online").asBoolean()).isFalse();
    assertThat(texts(kandyOne.get("attention")))
        .containsExactly("LOCKED", "OFFLINE_OVER_A_DAY", "SALES_WAITING_OFFLINE");
  }

  @Test
  void aBranchManagerSeesOnlyTheirBranchsDevices() throws Exception {
    HttpResponse<String> response = get("/api/v1/devices", colomboLead);

    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    assertThat(ids(JSON.readTree(response.body()))).containsExactly(frontDevice.toString());
    assertThat(code(get("/api/v1/devices/" + kandyDevice, colomboLead), 403)).isEqualTo("AUTH-003");
  }

  @Test
  void oneDeviceComesWithItsRecentHeartbeatsNewestFirst() throws Exception {
    HttpResponse<String> response = get("/api/v1/devices/" + frontDevice, colomboLead);

    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    JsonNode detail = JSON.readTree(response.body());
    assertThat(detail.get("device").get("registerCode").asString()).isEqualTo("CMB01-R01");
    List<Integer> queues = new ArrayList<>();
    detail.get("recentHeartbeats").forEach(beat -> queues.add(beat.get("queueDepth").asInt()));
    assertThat(queues).containsExactly(2, 9);
    // A retired device is still there to look at.
    HttpResponse<String> old = get("/api/v1/devices/" + retired, colomboLead);
    assertThat(old.statusCode()).as(old.body()).isEqualTo(200);
    assertThat(JSON.readTree(old.body()).get("device").get("status").asString())
        .isEqualTo("RETIRED");
  }

  @Test
  void aCashierSeesNoDevicesAndAnUnknownOneIsNotFound() throws Exception {
    assertThat(code(get("/api/v1/devices", cashier), 403)).isEqualTo("AUTH-003");
    assertThat(code(get("/api/v1/devices/" + frontDevice, cashier), 403)).isEqualTo("AUTH-003");
    assertThat(get("/api/v1/devices/" + UUID.randomUUID(), everywhere).statusCode()).isEqualTo(404);
  }

  // ---- Helpers --------------------------------------------------------------------------------

  UUID register(UUID branch, String code, boolean archived) {
    return WebIntegrationTest.owner
        .sql(
            "insert into register (tenant_id, branch_id, code, archived_at)"
                + " values (:t, :b, :c, case when :archived then now() end) returning id")
        .param("t", shop.tenant())
        .param("b", branch)
        .param("c", code)
        .param("archived", archived)
        .query(UUID.class)
        .single();
  }

  UUID device(UUID register, String status, String version, String seen) {
    return WebIntegrationTest.owner
        .sql(
            "insert into device (tenant_id, register_id, platform, public_key, status,"
                + " app_version, last_seen_at, created_at)"
                + " values (:t, :r, 'WINDOWS', 'key', :s, :v, "
                + seen
                + ", now() - interval '60 days') returning id")
        .param("t", shop.tenant())
        .param("r", register)
        .param("s", status)
        .param("v", version)
        .query(UUID.class)
        .single();
  }

  void heartbeat(UUID device, String at, int queue, int blocked, long skewMs) {
    WebIntegrationTest.owner
        .sql(
            "insert into device_heartbeat (tenant_id, device_id, at, queue_depth, blocked_items,"
                + " clock_skew_ms) values (:t, :d, "
                + at
                + ", :q, :b, :s)")
        .param("t", shop.tenant())
        .param("d", device)
        .param("q", queue)
        .param("b", blocked)
        .param("s", skewMs)
        .update();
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

  static List<String> ids(JsonNode list) {
    List<String> ids = new ArrayList<>();
    list.forEach(device -> ids.add(device.get("id").asString()));
    return ids;
  }

  static List<String> texts(JsonNode array) {
    List<String> texts = new ArrayList<>();
    array.forEach(item -> texts.add(item.asString()));
    return texts;
  }

  static String code(HttpResponse<String> response, int status) {
    assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
    return JSON.readTree(response.body()).get("code").asString();
  }

  HttpResponse<String> get(String path, String token) throws Exception {
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(
          HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
              .header("Accept", "application/json")
              .header("Authorization", "Bearer " + token)
              .GET()
              .build(),
          HttpResponse.BodyHandlers.ofString());
    }
  }
}
