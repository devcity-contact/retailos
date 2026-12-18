package com.devcity.retailos.tenancy.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.WebIntegrationTest;
import com.devcity.retailos.iam.Permission;
import com.devcity.retailos.iam.internal.service.AccessTokens;
import com.devcity.retailos.testdata.TestShop;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * BIZ-02 over HTTP, with the application logged in as {@code retailos_app}: anyone signed in to the
 * shop reads its business profile; only someone with {@code tenant.settings} in every branch
 * changes it, at the version they read, audited.
 */
class BusinessProfileIT extends WebIntegrationTest {

  static final JsonMapper JSON = JsonMapper.builder().build();

  @Autowired AccessTokens tokens;

  TestShop shop;
  String name;
  String owner;
  String branchOwner;
  String cashier;

  @BeforeEach
  void aShop() {
    name = "Profile shop " + UUID.randomUUID();
    shop = TestShop.create(WebIntegrationTest.owner, name, "CMB01");
    owner =
        tokenFor(
            person(
                null,
                Arrays.stream(Permission.values()).map(Permission::key).toArray(String[]::new)));
    branchOwner = tokenFor(person(shop.branch(), "tenant.settings"));
    cashier = tokenFor(person(null, "sale.create"));
  }

  @Test
  void anyoneSignedInReadsTheProfile() throws Exception {
    WebIntegrationTest.owner
        .sql(
            "insert into tenant_module (tenant_id, module_key, enabled) values (:t, 'PHARMACY',"
                + " true)")
        .param("t", shop.tenant())
        .update();

    HttpResponse<String> read = send("GET", "/api/v1/tenant", cashier, null, null);

    JsonNode profile = json(read, 200);
    assertThat(profile.get("id").asString()).isEqualTo(shop.tenant().toString());
    assertThat(profile.get("name").asString()).isEqualTo(name);
    assertThat(profile.get("status").asString()).isEqualTo("TRIAL");
    assertThat(profile.get("plan").asString()).isEqualTo("LITE");
    assertThat(profile.get("timeZone").asString()).isEqualTo("Asia/Colombo");
    assertThat(profile.get("enabledModules").get(0).asString()).isEqualTo("PHARMACY");
    assertThat(read.headers().firstValue("ETag")).hasValue("\"0\"");
  }

  @Test
  void anOwnerChangesTheProfileAtTheVersionTheyRead() throws Exception {
    HttpResponse<String> changed =
        send(
            "PUT",
            "/api/v1/tenant",
            owner,
            "{\"name\":\"Perera Pharmacy (Pvt) Ltd\",\"address\":\" 45 Galle Road, Colombo 03 \","
                + "\"phone\":\"0112345678\",\"vatNumber\":\"114128890-7000\"}",
            "\"0\"");

    JsonNode profile = json(changed, 200);
    assertThat(profile.get("name").asString()).isEqualTo("Perera Pharmacy (Pvt) Ltd");
    assertThat(profile.get("address").asString()).isEqualTo("45 Galle Road, Colombo 03");
    assertThat(profile.get("vatNumber").asString()).isEqualTo("114128890-7000");
    assertThat(changed.headers().firstValue("ETag")).hasValue("\"1\"");
    Map<String, Object> audited =
        WebIntegrationTest.owner
            .sql(
                "select before::text as before, after::text as after from audit_log"
                    + " where tenant_id = :t and action = 'tenant.changed'")
            .param("t", shop.tenant())
            .query()
            .singleRow();
    assertThat(String.valueOf(audited.get("before"))).contains(name);
    assertThat(String.valueOf(audited.get("after"))).contains("114128890-7000");

    HttpResponse<String> cleared =
        send(
            "PUT",
            "/api/v1/tenant",
            owner,
            "{\"name\":\"Perera Pharmacy\",\"address\":\"\",\"vatNumber\":\"\"}",
            "\"1\"");
    JsonNode again = json(cleared, 200);
    assertThat(again.path("vatNumber").asString(null)).as("not registered for VAT").isNull();
    assertThat(again.path("address").asString(null)).isNull();

    assertThat(send("PUT", "/api/v1/tenant", owner, "{\"name\":\"Stale\"}", "\"1\"").statusCode())
        .isEqualTo(412);
    assertThat(send("PUT", "/api/v1/tenant", owner, "{\"name\":\"No version\"}", null).statusCode())
        .isEqualTo(428);
  }

  @Test
  void aCashierOrSomeoneWithSettingsInOneBranchCantChangeIt() throws Exception {
    assertThat(send("PUT", "/api/v1/tenant", cashier, "{\"name\":\"Taken\"}", "\"0\"").statusCode())
        .isEqualTo(403);
    assertThat(
            send("PUT", "/api/v1/tenant", branchOwner, "{\"name\":\"Taken\"}", "\"0\"")
                .statusCode())
        .isEqualTo(403);
  }

  @Test
  void aMalformedVatNumberOrNoNameIsRefused() throws Exception {
    JsonNode badVat =
        json(
            send(
                "PUT",
                "/api/v1/tenant",
                owner,
                "{\"name\":\"Shop\",\"vatNumber\":\"12345\"}",
                "\"0\""),
            400);
    assertThat(badVat.get("errors").get(0).get("field").asString()).isEqualTo("vatNumber");
    json(send("PUT", "/api/v1/tenant", owner, "{\"name\":\" \"}", "\"0\""), 400);
  }

  // ---- Helpers --------------------------------------------------------------------------------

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
