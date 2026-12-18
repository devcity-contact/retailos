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
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * BIZ-05 over HTTP, with the application logged in as {@code retailos_app}: the owner switches an
 * industry module on and off, audited, and the business profile lists the modules switched on.
 */
class IndustryModulesIT extends WebIntegrationTest {

  static final JsonMapper JSON = JsonMapper.builder().build();

  @Autowired AccessTokens tokens;

  TestShop shop;
  String owner;
  String branchOwner;
  String cashier;

  @BeforeEach
  void aShop() {
    shop = TestShop.create(WebIntegrationTest.owner, "Modules shop " + UUID.randomUUID(), "CMB01");
    owner =
        tokenFor(
            person(
                null,
                Arrays.stream(Permission.values()).map(Permission::key).toArray(String[]::new)));
    branchOwner = tokenFor(person(shop.branch(), "tenant.modules"));
    cashier = tokenFor(person(null, "sale.create"));
  }

  @Test
  void theOwnerSwitchesAModuleOnAndOffAndTheProfileListsIt() throws Exception {
    JsonNode on =
        json(send("PUT", "/api/v1/tenant/modules/PHARMACY", owner, "{\"enabled\":true}"), 200);

    assertThat(on.get("key").asString()).isEqualTo("PHARMACY");
    assertThat(on.get("enabled").asBoolean()).isTrue();
    assertThat(modules()).containsExactly("PHARMACY");

    json(send("PUT", "/api/v1/tenant/modules/GROCERY", owner, "{\"enabled\":true}"), 200);
    assertThat(modules()).containsExactly("GROCERY", "PHARMACY");

    JsonNode off =
        json(send("PUT", "/api/v1/tenant/modules/PHARMACY", owner, "{\"enabled\":false}"), 200);
    assertThat(off.get("enabled").asBoolean()).isFalse();
    assertThat(modules()).containsExactly("GROCERY");
    assertThat(audited())
        .containsExactly(
            "tenant.module_enabled PHARMACY",
            "tenant.module_enabled GROCERY",
            "tenant.module_disabled PHARMACY");
  }

  @Test
  void savingTheStateAModuleAlreadyHasChangesNothing() throws Exception {
    json(send("PUT", "/api/v1/tenant/modules/GROCERY", owner, "{\"enabled\":false}"), 200);
    json(send("PUT", "/api/v1/tenant/modules/GROCERY", owner, "{\"enabled\":true}"), 200);
    JsonNode again =
        json(send("PUT", "/api/v1/tenant/modules/GROCERY", owner, "{\"enabled\":true}"), 200);

    assertThat(again.get("enabled").asBoolean()).isTrue();
    assertThat(audited()).containsExactly("tenant.module_enabled GROCERY");
  }

  @Test
  void onlyAnOwnerSwitchesModules() throws Exception {
    assertThat(
            send("PUT", "/api/v1/tenant/modules/PHARMACY", cashier, "{\"enabled\":true}")
                .statusCode())
        .isEqualTo(403);
    assertThat(
            send("PUT", "/api/v1/tenant/modules/PHARMACY", branchOwner, "{\"enabled\":true}")
                .statusCode())
        .isEqualTo(403);
    assertThat(modules()).isEmpty();
  }

  @Test
  void anUnknownModuleOrAMissingStateIsRefused() throws Exception {
    JsonNode key =
        json(send("PUT", "/api/v1/tenant/modules/SALON", owner, "{\"enabled\":true}"), 400);
    JsonNode state = json(send("PUT", "/api/v1/tenant/modules/PHARMACY", owner, "{}"), 400);

    assertThat(key.get("errors").get(0).get("field").asString()).isEqualTo("key");
    assertThat(state.get("errors").get(0).get("field").asString()).isEqualTo("enabled");
    assertThat(modules()).isEmpty();
  }

  List<String> modules() throws Exception {
    JsonNode profile = json(send("GET", "/api/v1/tenant", owner, null), 200);
    return profile.get("enabledModules").valueStream().map(JsonNode::asString).toList();
  }

  List<String> audited() {
    return WebIntegrationTest.owner
        .sql(
            "select action || ' ' || (after ->> 'module') from audit_log"
                + " where tenant_id = :t and action like 'tenant.module%' order by seq")
        .param("t", shop.tenant())
        .query(String.class)
        .list();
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

  HttpResponse<String> send(String method, String path, String token, String body)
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
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
  }
}
