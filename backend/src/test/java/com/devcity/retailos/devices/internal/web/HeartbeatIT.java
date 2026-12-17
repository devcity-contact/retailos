package com.devcity.retailos.devices.internal.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.devcity.retailos.WebIntegrationTest;
import com.devcity.retailos.devices.internal.service.HeartbeatCleanupJob;
import com.devcity.retailos.iam.internal.service.AccessTokens;
import com.devcity.retailos.testdata.TestShop;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * DEVC-07 over HTTP, with the application logged in as {@code retailos_app}: a register's heartbeat
 * is kept, its device notes the contact, and old heartbeats are deleted at night.
 */
class HeartbeatIT extends WebIntegrationTest {

  static final JsonMapper JSON = JsonMapper.builder().build();

  @Autowired AccessTokens tokens;
  @Autowired HeartbeatCleanupJob cleanup;

  TestShop shop;
  UUID colombo;
  UUID device;
  String register;

  @BeforeEach
  void anEnrolledRegister() {
    shop =
        TestShop.create(WebIntegrationTest.owner, "Heartbeat shop " + UUID.randomUUID(), "CMB01");
    colombo = shop.branch();
    device =
        WebIntegrationTest.owner
            .sql(
                "insert into device (tenant_id, register_id, platform, public_key, app_version)"
                    + " values (:t, :r, 'WINDOWS', 'key', '1.5.0') returning id")
            .param("t", shop.tenant())
            .param("r", shop.register())
            .query(UUID.class)
            .single();
    register = tokens.issueForDevice(shop.tenant(), colombo, device).value();
  }

  @Test
  void aRegistersHeartbeatIsKeptAndItsDeviceNotesTheContact() throws Exception {
    Instant before = Instant.now();
    Instant pulled = before.minus(Duration.ofMinutes(3)).truncatedTo(ChronoUnit.MILLIS);
    Instant pushed = before.minus(Duration.ofMinutes(1)).truncatedTo(ChronoUnit.MILLIS);
    HttpResponse<String> response =
        beat(
            register,
            "1.6.2",
            "{\"queueDepth\":12,\"blockedItems\":1,\"printerStatus\":\"PAPER_LOW\","
                + "\"freeDiskMb\":20480,\"lastPullAt\":\""
                + pulled
                + "\",\"lastPushAt\":\""
                + pushed
                + "\",\"sentAt\":\""
                + before.plus(Duration.ofMinutes(5))
                + "\"}");

    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    JsonNode answer = JSON.readTree(response.body());
    assertThat(answer.get("minimumAppVersion").isNull()).isTrue();
    assertThat(Instant.parse(answer.get("serverTime").asString()))
        .isBetween(before.minusSeconds(1), Instant.now().plusSeconds(1));
    assertThat(answer.get("commands")).isEmpty();

    Map<String, Object> kept =
        WebIntegrationTest.owner
            .sql(
                "select app_version, queue_depth, blocked_items, printer_status, free_disk_mb,"
                    + " last_pull_at, last_push_at, clock_skew_ms from device_heartbeat"
                    + " where device_id = :d")
            .param("d", device)
            .query()
            .singleRow();
    assertThat(kept)
        .containsEntry("app_version", "1.6.2")
        .containsEntry("queue_depth", 12)
        .containsEntry("blocked_items", 1)
        .containsEntry("printer_status", "PAPER_LOW")
        .containsEntry("free_disk_mb", 20480L);
    assertThat(instant(kept.get("last_pull_at"))).isEqualTo(pulled);
    assertThat(instant(kept.get("last_push_at"))).isEqualTo(pushed);
    // The register's clock is five minutes ahead.
    assertThat((Long) kept.get("clock_skew_ms")).isCloseTo(300_000L, within(30_000L));

    Map<String, Object> seen =
        WebIntegrationTest.owner
            .sql("select app_version, last_seen_at from device where id = :d")
            .param("d", device)
            .query()
            .singleRow();
    assertThat(seen).containsEntry("app_version", "1.6.2");
    assertThat(instant(seen.get("last_seen_at"))).isAfterOrEqualTo(before.minusSeconds(1));
  }

  @Test
  void aRegisterWithoutAPrinterOrAVersionSendsJustItsQueue() throws Exception {
    HttpResponse<String> response = beat(register, null, "{\"queueDepth\":0}");

    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    Map<String, Object> kept =
        WebIntegrationTest.owner
            .sql("select app_version, printer_status from device_heartbeat where device_id = :d")
            .param("d", device)
            .query()
            .singleRow();
    assertThat(kept.get("app_version")).isNull();
    assertThat(kept.get("printer_status")).isNull();
    // The device keeps the version it had.
    assertThat(
            WebIntegrationTest.owner
                .sql("select app_version from device where id = :d")
                .param("d", device)
                .query(String.class)
                .single())
        .isEqualTo("1.5.0");
  }

  @Test
  void onlyTheRegistersOwnTokenMaySendIt() throws Exception {
    UUID cashier = shop.user("Sachini");
    shop.grant(cashier, shop.role("Till", "sale.create"), colombo);
    int version =
        WebIntegrationTest.owner
            .sql("select token_version from app_user where id = :id")
            .param("id", cashier)
            .query(Integer.class)
            .single();
    String alone =
        tokens
            .issue(new AccessTokens.Subject(cashier, shop.tenant(), null, null, List.of(), version))
            .value();
    String onTheRegister =
        tokens
            .issue(
                new AccessTokens.Subject(
                    cashier, shop.tenant(), colombo, device, List.of(), version))
            .value();

    assertThat(beatWithoutDevice(alone).statusCode()).isEqualTo(403);
    assertThat(beat(onTheRegister, "1.6.0", "{\"queueDepth\":0}").statusCode()).isEqualTo(403);
    assertThat(heartbeats()).isZero();
  }

  @Test
  void nonsenseIsRefused() throws Exception {
    assertThat(beat(register, "1.6.0", "{\"queueDepth\":-1}").statusCode()).isEqualTo(400);
    assertThat(beat(register, "1.6.0", "{}").statusCode()).isEqualTo(400);
    assertThat(
            beat(register, "1.6.0", "{\"queueDepth\":0,\"printerStatus\":\"ON_FIRE\"}")
                .statusCode())
        .isEqualTo(400);
    assertThat(heartbeats()).isZero();
  }

  @Test
  void aLockedRegisterIsToldItsLocked() throws Exception {
    WebIntegrationTest.owner
        .sql("update device set status = 'LOCKED' where id = :d")
        .param("d", device)
        .update();

    HttpResponse<String> response = beat(register, "1.6.0", "{\"queueDepth\":3}");

    assertThat(response.statusCode()).isEqualTo(403);
    assertThat(JSON.readTree(response.body()).get("code").asString()).isEqualTo("DEV-002");
  }

  @Test
  void heartbeatsOlderThanAWeekAreDeletedAtNight() {
    for (Duration age : List.of(Duration.ofDays(8), Duration.ofDays(6))) {
      WebIntegrationTest.owner
          .sql(
              "insert into device_heartbeat (tenant_id, device_id, at, queue_depth)"
                  + " values (:t, :d, now() - make_interval(days => :days), 0)")
          .param("t", shop.tenant())
          .param("d", device)
          .param("days", (int) age.toDays())
          .update();
    }

    assertThat(cleanup.cleanUp()).isGreaterThanOrEqualTo(1);

    assertThat(
            WebIntegrationTest.owner
                .sql(
                    "select extract(day from now() - at)::int from device_heartbeat"
                        + " where device_id = :d")
                .param("d", device)
                .query(Integer.class)
                .list())
        .containsExactly(6);
  }

  // ---- Helpers --------------------------------------------------------------------------------

  int heartbeats() {
    return WebIntegrationTest.owner
        .sql("select count(*) from device_heartbeat where device_id = :d")
        .param("d", device)
        .query(Integer.class)
        .single();
  }

  static Instant instant(Object value) {
    return value instanceof java.sql.Timestamp t
        ? t.toInstant()
        : ((java.time.OffsetDateTime) value).toInstant();
  }

  HttpResponse<String> beat(String token, String version, String body) throws Exception {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/sync/v1/heartbeat"))
            .header("X-Device-Id", device.toString());
    if (version != null) {
      request.header("X-App-Version", version);
    }
    return send(request, token, body);
  }

  HttpResponse<String> beatWithoutDevice(String token) throws Exception {
    return send(
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/sync/v1/heartbeat")),
        token,
        "{\"queueDepth\":0}");
  }

  HttpResponse<String> send(HttpRequest.Builder request, String token, String body)
      throws Exception {
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(
          request
              .header("Accept", "application/json")
              .header("Content-Type", "application/json")
              .header("Authorization", "Bearer " + token)
              .POST(HttpRequest.BodyPublishers.ofString(body))
              .build(),
          HttpResponse.BodyHandlers.ofString());
    }
  }
}
