package com.devcity.retailos.devices.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.WebIntegrationTest;
import com.devcity.retailos.devices.internal.service.EnrollmentCodes;
import com.devcity.retailos.iam.internal.service.AccessTokens;
import com.devcity.retailos.testdata.TestShop;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * DEVC-02 over HTTP, with the application logged in as {@code retailos_app}: one-time enrollment
 * codes for a register, and who may make them.
 */
class EnrollmentCodesIT extends WebIntegrationTest {

  static final JsonMapper JSON = JsonMapper.builder().build();

  @Autowired AccessTokens tokens;

  TestShop shop;
  UUID colombo;
  UUID kandy;
  UUID frontTill;
  UUID kandyTill;
  String lead;
  String cashier;

  @BeforeEach
  void aShopWithTwoBranches() {
    shop =
        TestShop.create(WebIntegrationTest.owner, "Enrollment shop " + UUID.randomUUID(), "CMB01");
    colombo = shop.branch();
    kandy = shop.branch("KDY01");
    frontTill = shop.register();
    kandyTill =
        WebIntegrationTest.owner
            .sql(
                "insert into register (tenant_id, branch_id, code) values (:t, :b, 'R01')"
                    + " returning id")
            .param("t", shop.tenant())
            .param("b", kandy)
            .query(UUID.class)
            .single();
    lead = tokenFor(person(colombo, "device.manage"));
    cashier = tokenFor(person(null, "sale.create"));
  }

  @Test
  void aDeviceManagerGetsACodeShownOnce() throws Exception {
    Instant before = Instant.now();
    HttpResponse<String> made = post(frontTill, lead);

    assertThat(made.statusCode()).as(made.body()).isEqualTo(201);
    assertThat(made.headers().firstValue("Cache-Control"))
        .hasValueSatisfying(value -> assertThat(value).contains("no-store"));
    JsonNode code = JSON.readTree(made.body());
    assertThat(code.get("code").asString()).matches("[0-9A-Z]{4}-[0-9A-Z]{4}-[0-9A-Z]{4}");
    assertThat(Instant.parse(code.get("expiresAt").asString()))
        .isBetween(before.plus(Duration.ofMinutes(14)), before.plus(Duration.ofMinutes(16)));
    // Only its hash is kept.
    assertThat(
            WebIntegrationTest.owner
                .sql("select code_hash from device_enrollment where register_id = :r")
                .param("r", frontTill)
                .query(String.class)
                .list())
        .containsExactly(EnrollmentCodes.hash(code.get("code").asString()));
  }

  @Test
  void aNewCodeEndsTheUnusedOne() throws Exception {
    post(frontTill, lead);
    post(frontTill, lead);

    assertThat(
            WebIntegrationTest.owner
                .sql(
                    "select count(*) from device_enrollment where register_id = :r"
                        + " and used_at is null and expires_at > now()")
                .param("r", frontTill)
                .query(Integer.class)
                .single())
        .isEqualTo(1);
  }

  @Test
  void onlyForTheirBranchsActiveRegisters() throws Exception {
    HttpResponse<String> elsewhere = post(kandyTill, lead);
    assertThat(elsewhere.statusCode()).isEqualTo(403);
    assertThat(JSON.readTree(elsewhere.body()).get("detail").asString()).contains("device.manage");

    assertThat(post(frontTill, cashier).statusCode()).isEqualTo(403);
    assertThat(post(UUID.randomUUID(), lead).statusCode()).isEqualTo(404);

    WebIntegrationTest.owner
        .sql("update register set archived_at = now() where id = :r")
        .param("r", frontTill)
        .update();
    assertThat(post(frontTill, lead).statusCode()).as("a deactivated register").isEqualTo(404);
  }

  @Test
  void itIsAuditedWithoutTheCode() throws Exception {
    String code = JSON.readTree(post(frontTill, lead).body()).get("code").asString();

    List<String> entries =
        WebIntegrationTest.owner
            .sql(
                "select action || ' ' || entity_id || ' ' || coalesce(after::text, '')"
                    + " from audit_log where tenant_id = :t")
            .param("t", shop.tenant())
            .query(String.class)
            .list();
    assertThat(entries).hasSize(1);
    assertThat(entries.getFirst())
        .startsWith("enrollment_code.created " + frontTill)
        .doesNotContain(code);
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

  HttpResponse<String> post(UUID register, String token) throws Exception {
    HttpRequest request =
        HttpRequest.newBuilder(
                URI.create(
                    "http://localhost:"
                        + port
                        + "/api/v1/registers/"
                        + register
                        + "/enrollment-codes"))
            .header("Accept", "application/json")
            .header("Authorization", "Bearer " + token)
            .POST(HttpRequest.BodyPublishers.noBody())
            .build();
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
  }
}
