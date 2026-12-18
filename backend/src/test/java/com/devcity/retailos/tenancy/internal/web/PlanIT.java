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
 * BIZ-06 over HTTP, with the application logged in as {@code retailos_app}: the shop's plan, its
 * limits and use, and {@code 403 PLAN-001} when adding a branch, register or user over the plan, or
 * switching on an industry module on Lite. A shop on trial has Business's limits.
 */
class PlanIT extends WebIntegrationTest {

  static final JsonMapper JSON = JsonMapper.builder().build();

  @Autowired AccessTokens tokens;

  TestShop shop;
  UUID ownerId;
  String owner;
  UUID cashierId;
  String cashier;

  @BeforeEach
  void aShop() {
    shop = TestShop.create(WebIntegrationTest.owner, "Plan shop " + UUID.randomUUID(), "CMB01");
    ownerId =
        person(
            null, Arrays.stream(Permission.values()).map(Permission::key).toArray(String[]::new));
    owner = tokenFor(ownerId);
    cashierId = person(null, "sale.create");
    cashier = tokenFor(cashierId);
  }

  @Test
  void aShopOnTrialHasBusinesssLimitsAndSeesItsUse() throws Exception {
    JsonNode plan = json(send("GET", "/api/v1/tenant/plan", owner, null, null), 200);

    assertThat(plan.get("plan").asString()).isEqualTo("LITE");
    assertThat(plan.get("effectivePlan").asString()).isEqualTo("BUSINESS");
    assertThat(plan.get("status").asString()).isEqualTo("TRIAL");
    assertThat(plan.get("modules").asString()).isEqualTo("ADD_ON");
    JsonNode limits = plan.get("limits");
    assertThat(limits.get("branches").get("allowed").asInt()).isEqualTo(5);
    assertThat(limits.get("branches").get("used").asLong()).isEqualTo(1);
    assertThat(limits.get("registers").get("allowed").asInt())
        .as("3 in its one branch")
        .isEqualTo(3);
    assertThat(limits.get("registers").get("used").asLong()).isEqualTo(1);
    assertThat(limits.get("users").get("allowed").asInt()).isEqualTo(25);
    assertThat(limits.get("users").get("used").asLong()).isEqualTo(2);
    assertThat(absent(limits.get("products").path("used")))
        .as("nothing counts products before CATL-03")
        .isTrue();
    assertThat(plan.get("registersPerBranch").asInt()).isEqualTo(3);
    assertThat(features(plan)).contains("CUSTOM_ROLES", "AUDIT_VIEWER", "BATCHES");
  }

  @Test
  void enterpriseIsUnlimited() throws Exception {
    plan("ENTERPRISE", 0);

    JsonNode plan = json(send("GET", "/api/v1/tenant/plan", owner, null, null), 200);

    assertThat(plan.get("effectivePlan").asString()).isEqualTo("ENTERPRISE");
    assertThat(plan.get("modules").asString()).isEqualTo("INCLUDED");
    assertThat(absent(plan.get("limits").get("users").path("allowed"))).isTrue();
    assertThat(plan.get("limits").get("users").get("used").asLong()).isEqualTo(2);
  }

  @Test
  void liteAllowsOneBranchAndTwoUsersAndNoIndustryModules() throws Exception {
    plan("LITE", 0);

    JsonNode branch =
        json(
            send(
                "POST", "/api/v1/branches", owner, "{\"code\":\"KDY01\",\"name\":\"Kandy\"}", null),
            403);
    JsonNode user = json(addUser("Third person"), 403);
    JsonNode module =
        json(
            send("PUT", "/api/v1/tenant/modules/PHARMACY", owner, "{\"enabled\":true}", null), 403);

    assertThat(branch.get("code").asString()).isEqualTo("PLAN-001");
    assertThat(branch.get("detail").asString()).contains("Branches your plan allows: 1.");
    assertThat(user.get("detail").asString()).contains("Users your plan allows: 2.");
    assertThat(module.get("detail").asString()).contains("Industry modules");
    assertThat(
            send("PUT", "/api/v1/tenant/modules/PHARMACY", owner, "{\"enabled\":false}", null)
                .statusCode())
        .as("switching one off is always allowed")
        .isEqualTo(200);
    assertThat(count("select count(*) from branch where tenant_id = :t")).isEqualTo(1);
    assertThat(count("select count(*) from app_user where tenant_id = :t")).isEqualTo(2);
  }

  @Test
  void someoneTurnedOffFreesTheirPlace() throws Exception {
    plan("LITE", 0);
    assertThat(addUser("Third").statusCode()).isEqualTo(403);

    WebIntegrationTest.owner
        .sql("update app_user set active = false where id = :id")
        .param("id", cashierId)
        .update();

    HttpResponse<String> added = addUser("Third");
    assertThat(added.statusCode()).as(added.body()).isEqualTo(201);
  }

  @Test
  void eachBranchHasThePlansRegistersAndExtraOnesCanGoInAny() throws Exception {
    plan("STARTER", 0);

    assertThat(addRegister("R02").statusCode()).isEqualTo(201);
    JsonNode over = json(addRegister("R03"), 403);
    assertThat(over.get("detail").asString())
        .contains("Registers your plan includes in each branch: 2.");

    plan("STARTER", 1);
    assertThat(addRegister("R03").statusCode()).as("the extra register bought").isEqualTo(201);
    assertThat(addRegister("R04").statusCode()).isEqualTo(403);
  }

  @Test
  void turningARegisterBackOnNeedsRoomToo() throws Exception {
    plan("STARTER", 0);
    WebIntegrationTest.owner
        .sql("update register set archived_at = now() where id = :id")
        .param("id", shop.register())
        .update();
    long version =
        WebIntegrationTest.owner
            .sql("select version from register where id = :id")
            .param("id", shop.register())
            .query(Long.class)
            .single();
    assertThat(addRegister("R02").statusCode()).isEqualTo(201);
    assertThat(addRegister("R03").statusCode()).isEqualTo(201);

    HttpResponse<String> backOn =
        send(
            "PUT",
            "/api/v1/registers/" + shop.register(),
            owner,
            "{\"name\":\"Front\",\"active\":true}",
            "\"" + version + "\"");
    HttpResponse<String> renamed =
        send(
            "PUT",
            "/api/v1/registers/" + shop.register(),
            owner,
            "{\"name\":\"Front\",\"active\":false}",
            "\"" + version + "\"");

    assertThat(json(backOn, 403).get("code").asString()).isEqualTo("PLAN-001");
    assertThat(renamed.statusCode()).as("renaming it while off is fine").isEqualTo(200);
  }

  @Test
  void customRolesAndBranchManagersStartAtBusiness() throws Exception {
    plan("STARTER", 0);
    UUID till = shop.role("Till " + UUID.randomUUID(), "sale.create");

    JsonNode role =
        json(
            send(
                "POST",
                "/api/v1/roles",
                owner,
                "{\"name\":\"Night shift\",\"permissions\":[\"sale.create\"]}",
                null),
            403);
    JsonNode branchOnly =
        json(
            send(
                "POST",
                "/api/v1/users",
                owner,
                "{\"fullName\":\"Kasun\",\"language\":\"en\",\"roles\":[{\"roleId\":\"%s\",\"branchId\":\"%s\"}]}"
                    .formatted(till, shop.branch()),
                null),
            403);
    HttpResponse<String> everyBranch =
        send(
            "POST",
            "/api/v1/users",
            owner,
            "{\"fullName\":\"Kasun\",\"language\":\"en\",\"roles\":[{\"roleId\":\"%s\"}]}"
                .formatted(till),
            null);

    assertThat(role.get("code").asString()).isEqualTo("PLAN-001");
    assertThat(role.get("detail").asString()).contains("Custom roles");
    assertThat(branchOnly.get("detail").asString()).contains("branch managers");
    assertThat(everyBranch.statusCode()).as(everyBranch.body()).isEqualTo(201);
    assertThat(count("select count(*) from app_user where tenant_id = :t")).isEqualTo(3);
  }

  @Test
  void onTrialCustomRolesCanBeMade() throws Exception {
    HttpResponse<String> role =
        send(
            "POST",
            "/api/v1/roles",
            owner,
            "{\"name\":\"Night shift\",\"permissions\":[\"sale.create\"]}",
            null);

    assertThat(role.statusCode()).as(role.body()).isEqualTo(201);
  }

  @Test
  void theAuditViewerStartsAtBusinessAfterThePermissionCheck() throws Exception {
    plan("STARTER", 0);

    JsonNode viewer = json(send("GET", "/api/v1/audit", owner, null, null), 403);
    JsonNode notAllowed = json(send("GET", "/api/v1/audit", cashier, null, null), 403);

    assertThat(viewer.get("code").asString()).isEqualTo("PLAN-001");
    assertThat(viewer.get("detail").asString()).contains("audit log viewer");
    assertThat(notAllowed.get("code").asString()).as("permissions first").isEqualTo("AUTH-003");
    plan("BUSINESS", 0);
    assertThat(send("GET", "/api/v1/audit", owner, null, null).statusCode()).isEqualTo(200);
  }

  @Test
  void aCashierCantSeeThePlan() throws Exception {
    assertThat(send("GET", "/api/v1/tenant/plan", cashier, null, null).statusCode()).isEqualTo(403);
  }

  // ---- Helpers --------------------------------------------------------------------------------

  void plan(String plan, int extraRegisters) {
    WebIntegrationTest.owner
        .sql(
            "update tenant set status = 'ACTIVE', plan = :plan, extra_registers = :extra"
                + " where id = :t")
        .param("plan", plan)
        .param("extra", extraRegisters)
        .param("t", shop.tenant())
        .update();
  }

  long count(String sql) {
    return WebIntegrationTest.owner.sql(sql).param("t", shop.tenant()).query(Long.class).single();
  }

  HttpResponse<String> addUser(String name) throws Exception {
    UUID role = shop.role("Till " + UUID.randomUUID(), "sale.create");
    return send(
        "POST",
        "/api/v1/users",
        owner,
        // In every branch: a role limited to one is a feature of its own (branch managers).
        "{\"fullName\":\"%s\",\"language\":\"en\",\"roles\":[{\"roleId\":\"%s\"}]}"
            .formatted(name, role),
        null);
  }

  HttpResponse<String> addRegister(String code) throws Exception {
    return send(
        "POST",
        "/api/v1/branches/" + shop.branch() + "/registers",
        owner,
        "{\"code\":\"%s\"}".formatted(code),
        null);
  }

  static boolean absent(JsonNode node) {
    return node.isMissingNode() || node.isNull();
  }

  static List<String> features(JsonNode plan) {
    return plan.get("features").valueStream().map(JsonNode::asString).toList();
  }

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
