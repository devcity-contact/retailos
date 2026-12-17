package com.devcity.retailos.devices.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.WebIntegrationTest;
import com.devcity.retailos.iam.internal.service.AccessTokens;
import com.devcity.retailos.iam.internal.service.PasswordHasher;
import com.devcity.retailos.testdata.TestShop;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * DEVC-05 over HTTP, with the application logged in as {@code retailos_app}: with a minimum app
 * version set, a register below it is answered {@code 426 DEV-004}.
 */
@TestPropertySource(properties = "retailos.devices.minimum-app-version=1.6.0")
class AppVersionIT extends WebIntegrationTest {

  static final JsonMapper JSON = JsonMapper.builder().build();
  static final AtomicInteger ADDRESSES = new AtomicInteger();
  static final String PIN = "4831";

  @Autowired AccessTokens tokens;
  @Autowired PasswordHasher hasher;

  TestShop shop;
  UUID device;
  String register;
  UUID sachini;

  @BeforeEach
  void anEnrolledRegisterAndACashier() {
    shop = TestShop.create(WebIntegrationTest.owner, "Version shop " + UUID.randomUUID(), "CMB01");
    UUID colombo = shop.branch();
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
    sachini = shop.user("Sachini");
    shop.grant(sachini, shop.role("Till", "sale.create"), colombo);
    WebIntegrationTest.owner
        .sql("update app_user set pin_hash = :h where id = :id")
        .param("h", hasher.hash(PIN))
        .param("id", sachini)
        .update();
  }

  @Test
  void aRegisterBelowTheMinimumIsToldToUpdate() throws Exception {
    HttpResponse<String> response = pin("1.5.9");

    assertThat(response.statusCode()).as(response.body()).isEqualTo(426);
    JsonNode problem = JSON.readTree(response.body());
    assertThat(problem.get("code").asString()).isEqualTo("DEV-004");
    assertThat(problem.get("detail").asString()).contains("1.5.9").contains("1.6.0");
  }

  @Test
  void aRegisterAtOrAboveTheMinimumCarriesOn() throws Exception {
    HttpResponse<String> response = pin("1.6.0");

    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
  }

  @Test
  void anOldAppCantEnrollEither() throws Exception {
    assertThat(enroll("1.5.0").statusCode()).isEqualTo(426);
    // A current one gets past the version, to the enrollment's own checks.
    HttpResponse<String> current = enroll("1.6.0");
    assertThat(current.statusCode()).as(current.body()).isEqualTo(400);
  }

  @Test
  void aRegisterBelowTheMinimumStillReportsAndHearsTheMinimum() throws Exception {
    HttpResponse<String> response =
        send(
            HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/sync/v1/heartbeat"))
                .header("Authorization", "Bearer " + register)
                .header("X-Device-Id", device.toString())
                .header("X-App-Version", "1.5.9")
                .POST(HttpRequest.BodyPublishers.ofString("{\"queueDepth\":4}")));

    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    assertThat(JSON.readTree(response.body()).get("minimumAppVersion").asString())
        .isEqualTo("1.6.0");
  }

  @Test
  void theDeviceListFlagsARegisterBelowTheMinimum() throws Exception {
    WebIntegrationTest.owner
        .sql("update device set app_version = '1.5.9' where id = :d")
        .param("d", device)
        .update();
    UUID lead = shop.user("Lead");
    shop.grant(lead, shop.role("Devices", "device.manage"), null);
    String token =
        tokens
            .issue(
                new AccessTokens.Subject(
                    lead, shop.tenant(), null, null, java.util.List.of(), version(lead)))
            .value();

    HttpResponse<String> response =
        send(
            HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/devices"))
                .header("Authorization", "Bearer " + token)
                .GET());

    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    assertThat(JSON.readTree(response.body()).get(0).get("attention").toString())
        .contains("BELOW_MINIMUM_VERSION");
  }

  int version(UUID user) {
    return WebIntegrationTest.owner
        .sql("select token_version from app_user where id = :id")
        .param("id", user)
        .query(Integer.class)
        .single();
  }

  HttpResponse<String> pin(String version) throws Exception {
    return send(
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/auth/pin"))
            .header("Authorization", "Bearer " + register)
            .header("X-Device-Id", device.toString())
            .header("X-App-Version", version)
            .POST(
                HttpRequest.BodyPublishers.ofString(
                    "{\"userId\":\"" + sachini + "\",\"pin\":\"" + PIN + "\"}")));
  }

  HttpResponse<String> enroll(String version) throws Exception {
    return send(
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/devices/enroll"))
            .header("X-App-Version", version)
            .POST(
                HttpRequest.BodyPublishers.ofString(
                    "{\"code\":\"ABCDEFGHJKMN\",\"platform\":\"WINDOWS\",\"publicKey\":\"key\"}")));
  }

  HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
    int n = ADDRESSES.incrementAndGet();
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(
          request
              .header("Accept", "application/json")
              .header("Content-Type", "application/json")
              .header("X-Forwarded-For", "198.20." + (n / 250) + "." + (n % 250 + 1))
              .build(),
          HttpResponse.BodyHandlers.ofString());
    }
  }
}
