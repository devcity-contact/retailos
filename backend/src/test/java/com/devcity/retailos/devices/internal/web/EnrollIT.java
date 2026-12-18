package com.devcity.retailos.devices.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.WebIntegrationTest;
import com.devcity.retailos.devices.internal.service.EnrollmentCodes;
import com.devcity.retailos.testdata.TestShop;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * DEVC-03 over HTTP, with the application logged in as {@code retailos_app}: a register enrolling
 * with a one-time code and its own key, before anyone is signed in.
 */
class EnrollIT extends WebIntegrationTest {

  static final JsonMapper JSON = JsonMapper.builder().build();
  static final AtomicInteger ADDRESSES = new AtomicInteger();

  TestShop shop;
  UUID register;
  String publicKey;

  @BeforeEach
  void aShopWithARegister() throws Exception {
    shop = TestShop.create(WebIntegrationTest.owner, "Enroll shop " + UUID.randomUUID(), "CMB01");
    register = shop.register();
    KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
    generator.initialize(new ECGenParameterSpec("secp256r1"));
    publicKey =
        Base64.getEncoder().encodeToString(generator.generateKeyPair().getPublic().getEncoded());
  }

  /** A code for the register, as a manager would get it (DEVC-02). */
  String code(String expiresIn) {
    String code = EnrollmentCodes.newCode();
    WebIntegrationTest.owner
        .sql(
            "insert into device_enrollment (tenant_id, register_id, code_hash, expires_at)"
                + " values (:t, :r, :h, now() + cast(:in as interval))")
        .param("t", shop.tenant())
        .param("r", register)
        .param("h", EnrollmentCodes.hash(code))
        .param("in", expiresIn)
        .update();
    return code;
  }

  @Test
  void aRegisterEnrollsWithItsCodeAndKey() throws Exception {
    HttpResponse<String> response = enroll(code("15 minutes"), publicKey);

    assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
    assertThat(response.headers().firstValue("Cache-Control"))
        .hasValueSatisfying(value -> assertThat(value).contains("no-store"));
    JsonNode enrolled = JSON.readTree(response.body());
    assertThat(enrolled.get("tenantId").asString()).isEqualTo(shop.tenant().toString());
    assertThat(enrolled.get("registerId").asString()).isEqualTo(register.toString());
    assertThat(enrolled.get("registerCode").asString()).isEqualTo("R01");
    assertThat(enrolled.get("branchCode").asString()).isEqualTo("CMB01");
    assertThat(enrolled.get("nextReceiptSeq").asLong()).isEqualTo(1);
    UUID device = UUID.fromString(enrolled.get("deviceId").asString());
    assertThat(
            WebIntegrationTest.owner
                .sql(
                    "select status || ' ' || platform || ' ' || public_key from device where id ="
                        + " :d")
                .param("d", device)
                .query(String.class)
                .single())
        .isEqualTo("ACTIVE WINDOWS " + publicKey);
  }

  @Test
  void aCodeWorksOnceHoweverItIsTyped() throws Exception {
    String code = code("15 minutes");

    assertThat(enroll(code.toLowerCase().replace("-", ""), publicKey).statusCode()).isEqualTo(201);
    HttpResponse<String> again = enroll(code, publicKey);
    assertThat(again.statusCode()).isEqualTo(400);
    assertThat(JSON.readTree(again.body()).get("code").asString()).isEqualTo("DEV-001");
  }

  @Test
  void anExpiredUnknownOrDeactivatedRegistersCodeDoesntWork() throws Exception {
    String expired = code("-1 minute");
    String deactivated = code("15 minutes");

    assertThat(problem(enroll(expired, publicKey))).isEqualTo("DEV-001");
    assertThat(problem(enroll(EnrollmentCodes.newCode(), publicKey))).isEqualTo("DEV-001");
    assertThat(problem(enroll("not a code", publicKey))).isEqualTo("DEV-001");
    WebIntegrationTest.owner
        .sql("update register set archived_at = now() where id = :r")
        .param("r", register)
        .update();
    assertThat(problem(enroll(deactivated, publicKey))).isEqualTo("DEV-001");
  }

  @Test
  void aBadKeyIsRefusedAndLeavesTheCodeUnused() throws Exception {
    String code = code("15 minutes");

    HttpResponse<String> refused = enroll(code, Base64.getEncoder().encodeToString(new byte[91]));
    assertThat(refused.statusCode()).isEqualTo(400);
    JsonNode problem = JSON.readTree(refused.body());
    assertThat(problem.get("code").asString()).isEqualTo("VAL-001");
    assertThat(problem.get("errors").get(0).get("field").asString()).isEqualTo("publicKey");
    assertThat(enroll(code, publicKey).statusCode()).isEqualTo(201);
  }

  @Test
  void aReplacementRetiresTheOldDeviceAndCarriesOnTheReceiptNumbers() throws Exception {
    UUID first =
        UUID.fromString(
            JSON.readTree(enroll(code("15 minutes"), publicKey).body()).get("deviceId").asString());
    WebIntegrationTest.owner
        .sql("update register set last_receipt_seq = 41 where id = :r")
        .param("r", register)
        .update();

    JsonNode second = JSON.readTree(enroll(code("15 minutes"), publicKey).body());

    assertThat(second.get("nextReceiptSeq").asLong()).isEqualTo(42);
    assertThat(
            WebIntegrationTest.owner
                .sql("select status from device where register_id = :r order by created_at")
                .param("r", register)
                .query(String.class)
                .list())
        .containsExactly("RETIRED", "ACTIVE");
    assertThat(second.get("deviceId").asString()).isNotEqualTo(first.toString());
  }

  @Test
  void anEnrollmentIsAudited() throws Exception {
    String device =
        JSON.readTree(enroll(code("15 minutes"), publicKey).body()).get("deviceId").asString();

    List<String> entries =
        WebIntegrationTest.owner
            .sql("select action || ' ' || device_id from audit_log where tenant_id = :t")
            .param("t", shop.tenant())
            .query(String.class)
            .list();
    assertThat(entries).containsExactly("device.enrolled " + device);
  }

  static String problem(HttpResponse<String> response) {
    assertThat(response.statusCode()).as(response.body()).isEqualTo(400);
    return JSON.readTree(response.body()).get("code").asString();
  }

  /** Each from its own address, so the per-address limit doesn't interfere. */
  @Test
  void liteHasNoWindowsRegistersButTheCodeStillEnrollsAnAndroidOne() throws Exception {
    WebIntegrationTest.owner
        .sql("update tenant set status = 'ACTIVE', plan = 'LITE' where id = :t")
        .param("t", shop.tenant())
        .update();
    String code = code("15 minutes");

    HttpResponse<String> windows = enroll(code, publicKey, "WINDOWS");
    HttpResponse<String> android = enroll(code, publicKey, "ANDROID");

    assertThat(windows.statusCode()).as(windows.body()).isEqualTo(403);
    assertThat(JSON.readTree(windows.body()).get("code").asString()).isEqualTo("PLAN-001");
    assertThat(JSON.readTree(windows.body()).get("detail").asString()).contains("Windows");
    assertThat(android.statusCode()).as(android.body()).isEqualTo(201);
  }

  HttpResponse<String> enroll(String code, String key) throws Exception {
    return enroll(code, key, "WINDOWS");
  }

  HttpResponse<String> enroll(String code, String key, String platform) throws Exception {
    int n = ADDRESSES.incrementAndGet();
    HttpRequest request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/devices/enroll"))
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .header("X-Forwarded-For", "192.0." + (n / 250) + "." + (n % 250 + 1))
            .POST(
                HttpRequest.BodyPublishers.ofString(
                    JSON.writeValueAsString(
                        java.util.Map.of(
                            "code",
                            code,
                            "publicKey",
                            key,
                            "platform",
                            platform,
                            "appVersion",
                            "1.4.2"))))
            .build();
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
  }
}
