package com.devcity.retailos.iam.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.WebIntegrationTest;
import com.devcity.retailos.iam.internal.service.AccessTokens;
import com.devcity.retailos.platform.web.RequestContext;
import com.devcity.retailos.testdata.TestShop;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * AUTZ-02 over HTTP, with the application logged in as {@code retailos_app}: listing, making and
 * changing a shop's roles, and who may.
 */
class RolesIT extends WebIntegrationTest {

  static final JsonMapper JSON = JsonMapper.builder().build();

  @Autowired AccessTokens tokens;
  @Autowired PlatformTransactionManager transactionManager;
  @Autowired JdbcClient jdbc;

  TestShop shop;
  UUID colombo;
  UUID ownerRole;
  String owner;
  String admin;
  String branchLead;
  String cashier;

  @BeforeEach
  void aShopWithItsBuiltInRoles() {
    shop = TestShop.create(WebIntegrationTest.owner, "Roles shop " + UUID.randomUUID(), "CMB01");
    colombo = shop.branch();
    // The six built-in roles, as at sign-up: the function seeds only the shop the transaction is
    // set to (TNT-02), so in a transaction for it, committed.
    RequestContext.forBackgroundWork(shop.tenant())
        .run(() ->
            new TransactionTemplate(transactionManager)
                .executeWithoutResult(status ->
                    jdbc.sql("select seed_tenant_reference_data(:t)")
                        .param("t", shop.tenant())
                        .query()
                        .listOfRows()));
    ownerRole = roleNamed("Owner");
    owner = tokenFor(person(ownerRole, null));
    admin = tokenFor(person(shop.role("Office admin", "user.manage", "sale.create"), null));
    branchLead = tokenFor(person(shop.role("Branch lead", "user.manage"), colombo));
    cashier = tokenFor(person(shop.role("Till only", "sale.create"), null));
  }

  @Test
  void listsTheBuiltInRolesFirstWithTheirPermissions() throws Exception {
    HttpResponse<String> response = send("GET", "/api/v1/roles", owner, null, null);

    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    JsonNode roles = JSON.readTree(response.body());
    assertThat(roles.get(0).get("builtIn").asBoolean()).isTrue();
    JsonNode ownerView = find(roles, "Owner");
    assertThat(ownerView.get("builtIn").asBoolean()).isTrue();
    assertThat(ownerView.get("permissions").toString()).contains("\"user.manage\"");
    assertThat(ownerView.has("version")).isTrue();
    assertThat(find(roles, "Till only").get("builtIn").asBoolean()).isFalse();
  }

  @Test
  void aBranchManagerListsRolesButMakesNone() throws Exception {
    assertThat(send("GET", "/api/v1/roles", branchLead, null, null).statusCode()).isEqualTo(200);

    HttpResponse<String> refused =
        send("POST", "/api/v1/roles", branchLead, role("Weekend", "sale.create"), null);
    assertThat(refused.statusCode()).isEqualTo(403);
    assertThat(code(refused)).isEqualTo("AUTH-003");
    assertThat(JSON.readTree(refused.body()).get("detail").asString()).contains("user.manage");
  }

  @Test
  void aCashierIsRefused() throws Exception {
    HttpResponse<String> list = send("GET", "/api/v1/roles", cashier, null, null);
    HttpResponse<String> make =
        send("POST", "/api/v1/roles", cashier, role("Mine", "sale.create"), null);

    assertThat(list.statusCode()).isEqualTo(403);
    assertThat(code(list)).isEqualTo("AUTH-003");
    assertThat(make.statusCode()).isEqualTo(403);
  }

  @Test
  void anOwnerMakesACustomRole() throws Exception {
    HttpResponse<String> made =
        send(
            "POST",
            "/api/v1/roles",
            owner,
            "{\"name\":\"  Night shift \",\"permissions\":[\"sale.void_open\",\"sale.create\"]}",
            null);

    assertThat(made.statusCode()).as(made.body()).isEqualTo(201);
    JsonNode role = JSON.readTree(made.body());
    assertThat(role.get("name").asString()).isEqualTo("Night shift");
    assertThat(role.get("builtIn").asBoolean()).isFalse();
    assertThat(role.get("permissions").toString())
        .isEqualTo("[\"sale.create\",\"sale.void_open\"]");
    assertThat(made.headers().firstValue("ETag")).hasValue("\"0\"");
    assertThat(made.headers().firstValue("Location"))
        .hasValueSatisfying(location ->
            assertThat(location).endsWith("/api/v1/roles/" + role.get("id").asString()));
    assertThat(JSON.readTree(send("GET", "/api/v1/roles", owner, null, null).body()).toString())
        .contains("Night shift");
  }

  @Test
  void aNameIsTakenWhateverItsCase() throws Exception {
    HttpResponse<String> taken =
        send("POST", "/api/v1/roles", owner, role("owner", "sale.create"), null);

    assertThat(taken.statusCode()).isEqualTo(400);
    JsonNode problem = JSON.readTree(taken.body());
    assertThat(problem.get("code").asString()).isEqualTo("VAL-001");
    assertThat(problem.get("errors").get(0).get("field").asString()).isEqualTo("name");
    assertThat(problem.get("errors").get(0).get("code").asString()).isEqualTo("NAME_TAKEN");
  }

  @Test
  void onlyPermissionsFromTheCatalogAndAtLeastOne() throws Exception {
    HttpResponse<String> unknown =
        send("POST", "/api/v1/roles", owner, role("Pilot", "sale.fly"), null);
    HttpResponse<String> none =
        send("POST", "/api/v1/roles", owner, "{\"name\":\"Empty\",\"permissions\":[]}", null);

    assertThat(unknown.statusCode()).isEqualTo(400);
    assertThat(code(unknown)).isEqualTo("VAL-001");
    assertThat(none.statusCode()).isEqualTo(400);
    assertThat(code(none)).isEqualTo("VAL-001");
  }

  @Test
  void nobodyGrantsAPermissionTheyDontHoldEverywhere() throws Exception {
    HttpResponse<String> stronger =
        send("POST", "/api/v1/roles", admin, role("Settings", "tenant.settings"), null);
    HttpResponse<String> same =
        send("POST", "/api/v1/roles", admin, role("Seller", "sale.create"), null);

    assertThat(stronger.statusCode()).isEqualTo(403);
    assertThat(code(stronger)).isEqualTo("AUTH-003");
    assertThat(JSON.readTree(stronger.body()).get("detail").asString()).contains("tenant.settings");
    assertThat(same.statusCode()).as(same.body()).isEqualTo(201);
  }

  @Test
  void anOwnerChangesACustomRoleAndItsHoldersTokensGoStale() throws Exception {
    JsonNode made =
        JSON.readTree(
            send("POST", "/api/v1/roles", owner, role("Stock", "stock.receive"), null).body());
    UUID role = UUID.fromString(made.get("id").asString());
    UUID holder = person(role, null);
    int before = tokenVersion(holder);

    HttpResponse<String> changed =
        send(
            "PUT",
            "/api/v1/roles/" + role,
            owner,
            "{\"name\":\"Stock team\",\"permissions\":[\"stock.receive\",\"stock.adjust\"]}",
            "\"0\"");

    assertThat(changed.statusCode()).as(changed.body()).isEqualTo(200);
    JsonNode view = JSON.readTree(changed.body());
    assertThat(view.get("name").asString()).isEqualTo("Stock team");
    assertThat(view.get("permissions").toString())
        .isEqualTo("[\"stock.receive\",\"stock.adjust\"]");
    assertThat(changed.headers().firstValue("ETag")).hasValue("\"1\"");
    assertThat(tokenVersion(holder)).isGreaterThan(before);
  }

  @Test
  void aChangeNeedsTheVersionItWasMadeFrom() throws Exception {
    JsonNode made =
        JSON.readTree(
            send("POST", "/api/v1/roles", owner, role("Floor", "sale.create"), null).body());
    String path = "/api/v1/roles/" + made.get("id").asString();

    HttpResponse<String> stale = send("PUT", path, owner, role("Floor 2", "sale.create"), "\"7\"");
    HttpResponse<String> missing = send("PUT", path, owner, role("Floor 2", "sale.create"), null);

    assertThat(stale.statusCode()).isEqualTo(412);
    assertThat(code(stale)).isEqualTo("REQ-006");
    assertThat(missing.statusCode()).isEqualTo(428);
    assertThat(code(missing)).isEqualTo("REQ-007");
  }

  @Test
  void aBuiltInRoleIsNeverChanged() throws Exception {
    HttpResponse<String> refused =
        send("PUT", "/api/v1/roles/" + ownerRole, owner, role("Boss", "sale.create"), "\"0\"");

    assertThat(refused.statusCode()).isEqualTo(409);
    assertThat(code(refused)).isEqualTo("AUTH-011");
  }

  @Test
  void anUnknownRoleIsNotFound() throws Exception {
    HttpResponse<String> missing =
        send(
            "PUT",
            "/api/v1/roles/" + UUID.randomUUID(),
            owner,
            role("Ghost", "sale.create"),
            "\"0\"");

    assertThat(missing.statusCode()).isEqualTo(404);
  }

  // ---- Helpers --------------------------------------------------------------------------------

  static String role(String name, String permission) {
    return "{\"name\":\"" + name + "\",\"permissions\":[\"" + permission + "\"]}";
  }

  static String code(HttpResponse<String> response) {
    return JSON.readTree(response.body()).get("code").asString();
  }

  static JsonNode find(JsonNode roles, String name) {
    for (JsonNode role : roles) {
      if (role.get("name").asString().equals(name)) {
        return role;
      }
    }
    throw new AssertionError("No role " + name + " in " + roles);
  }

  UUID roleNamed(String name) {
    return WebIntegrationTest.owner
        .sql("select id from role where tenant_id = :t and name = :name")
        .param("t", shop.tenant())
        .param("name", name)
        .query(UUID.class)
        .single();
  }

  UUID person(UUID role, UUID branch) {
    UUID user = shop.user("Person " + UUID.randomUUID());
    shop.grant(user, role, branch);
    return user;
  }

  int tokenVersion(UUID user) {
    return WebIntegrationTest.owner
        .sql("select token_version from app_user where id = :id")
        .param("id", user)
        .query(Integer.class)
        .single();
  }

  String tokenFor(UUID user) {
    return tokens
        .issue(
            new AccessTokens.Subject(
                user, shop.tenant(), null, null, List.of(), tokenVersion(user)))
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
