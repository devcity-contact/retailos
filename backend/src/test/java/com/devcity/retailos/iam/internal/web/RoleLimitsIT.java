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
 * AUTZ-05 over HTTP, with the application logged in as {@code retailos_app}: the limits per role,
 * the built-in roles' defaults from sign-up, and who may change them.
 */
class RoleLimitsIT extends WebIntegrationTest {

  static final JsonMapper JSON = JsonMapper.builder().build();

  @Autowired AccessTokens tokens;
  @Autowired PlatformTransactionManager transactionManager;
  @Autowired JdbcClient jdbc;

  TestShop shop;
  UUID colombo;
  UUID custom;
  String owner;
  String branchLead;
  String cashier;

  @BeforeEach
  void aShopAsAtSignUp() {
    shop = TestShop.create(WebIntegrationTest.owner, "Limits shop " + UUID.randomUUID(), "CMB01");
    colombo = shop.branch();
    // The built-in roles and their limits, as sign-up seeds them (in a transaction for the shop).
    RequestContext.forBackgroundWork(shop.tenant())
        .run(() ->
            new TransactionTemplate(transactionManager)
                .executeWithoutResult(status ->
                    jdbc.sql("select seed_tenant_reference_data(:t)")
                        .param("t", shop.tenant())
                        .query()
                        .listOfRows()));
    custom = shop.role("Night shift", "sale.create");
    owner = tokenFor(person(roleNamed("Owner"), null));
    branchLead = tokenFor(person(shop.role("Branch lead", "user.manage"), colombo));
    cashier = tokenFor(person(roleNamed("Cashier"), null));
  }

  @Test
  void theBuiltInRolesStartWithThePrototypesLimits() throws Exception {
    HttpResponse<String> response = send("GET", "/api/v1/role-limits", owner, null, null);

    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    JsonNode all = JSON.readTree(response.body());
    JsonNode cashierLimits = find(all, "Cashier");
    assertThat(cashierLimits.get("builtIn").asBoolean()).isTrue();
    assertThat(cashierLimits.get("discountMaxPct").asString()).isEqualTo("10.00");
    assertThat(cashierLimits.get("discountMaxAmount").asString()).isEqualTo("2000.0000");
    assertThat(cashierLimits.get("discountAbove").asString()).isEqualTo("PIN");
    assertThat(cashierLimits.get("refundMaxAmount").asString()).isEqualTo("2000.0000");
    JsonNode keeper = find(all, "Stock keeper");
    assertThat(keeper.get("discountAbove").asString()).isEqualTo("NO");
    assertThat(keeper.get("adjustMaxValue").asString()).isEqualTo("5000.0000");
    JsonNode ownerLimits = find(all, "Owner");
    assertThat(
            ownerLimits.path("refundMaxAmount").isMissingNode()
                || ownerLimits.get("refundMaxAmount").isNull())
        .as("the owner has no refund limit")
        .isTrue();
  }

  @Test
  void aRoleWithoutLimitsHasTheStrictest() throws Exception {
    JsonNode limits =
        find(
            JSON.readTree(send("GET", "/api/v1/role-limits", owner, null, null).body()),
            "Night shift");

    assertThat(limits.get("discountMaxPct").asString()).isEqualTo("0");
    assertThat(limits.get("refundMaxAmount").asString()).isEqualTo("0.0000");
    assertThat(limits.get("version").asLong()).isZero();
  }

  @Test
  void anOwnerSetsARolesLimits() throws Exception {
    HttpResponse<String> first =
        send(
            "PUT",
            "/api/v1/role-limits/" + custom,
            owner,
            limits("15", "\"5000\"", "PIN", "\"2500\"", "null"),
            "\"0\"");

    assertThat(first.statusCode()).as(first.body()).isEqualTo(200);
    JsonNode saved = JSON.readTree(first.body());
    assertThat(saved.get("discountMaxPct").asString()).isEqualTo("15.00");
    assertThat(saved.get("refundMaxAmount").asString()).isEqualTo("2500.0000");
    assertThat(saved.path("adjustMaxValue").isMissingNode() || saved.get("adjustMaxValue").isNull())
        .isTrue();
    assertThat(first.headers().firstValue("ETag")).hasValue("\"1\"");

    HttpResponse<String> second =
        send(
            "PUT",
            "/api/v1/role-limits/" + custom,
            owner,
            limits("20", "null", "NO", "\"0\"", "\"0\""),
            "\"1\"");
    assertThat(second.statusCode()).as(second.body()).isEqualTo(200);
    assertThat(second.headers().firstValue("ETag")).hasValue("\"2\"");
  }

  @Test
  void aChangeNeedsTheVersionItWasMadeFrom() throws Exception {
    String path = "/api/v1/role-limits/" + roleNamed("Cashier");
    String body = limits("12", "\"2000\"", "PIN", "\"2000\"", "\"0\"");

    assertThat(send("PUT", path, owner, body, "\"1\"").statusCode()).isEqualTo(412);
    assertThat(send("PUT", path, owner, body, null).statusCode()).isEqualTo(428);
    assertThat(send("PUT", path, owner, body, "\"0\"").statusCode()).isEqualTo(200);
  }

  @Test
  void limitsAreChecked() throws Exception {
    String path = "/api/v1/role-limits/" + custom;

    HttpResponse<String> tooHigh =
        send("PUT", path, owner, limits("101", "null", "PIN", "null", "null"), "\"0\"");
    HttpResponse<String> negative =
        send("PUT", path, owner, limits("5", "\"-1\"", "PIN", "null", "null"), "\"0\"");
    HttpResponse<String> unknownAbove =
        send("PUT", path, owner, limits("5", "null", "MAYBE", "null", "null"), "\"0\"");

    assertThat(tooHigh.statusCode()).isEqualTo(400);
    assertThat(negative.statusCode()).isEqualTo(400);
    JsonNode problem = JSON.readTree(negative.body());
    assertThat(problem.get("errors").get(0).get("field").asString()).isEqualTo("discountMaxAmount");
    assertThat(problem.get("errors").get(0).get("code").asString()).isEqualTo("TOO_SMALL");
    assertThat(unknownAbove.statusCode()).isEqualTo(400);
  }

  @Test
  void aBranchManagerReadsButDoesntChange() throws Exception {
    assertThat(send("GET", "/api/v1/role-limits", branchLead, null, null).statusCode())
        .isEqualTo(200);

    HttpResponse<String> refused =
        send(
            "PUT",
            "/api/v1/role-limits/" + custom,
            branchLead,
            limits("50", "null", "PIN", "null", "null"),
            "\"0\"");
    assertThat(refused.statusCode()).isEqualTo(403);
    assertThat(JSON.readTree(refused.body()).get("code").asString()).isEqualTo("AUTH-003");
  }

  @Test
  void aCashierIsRefused() throws Exception {
    HttpResponse<String> list = send("GET", "/api/v1/role-limits", cashier, null, null);
    HttpResponse<String> change =
        send(
            "PUT",
            "/api/v1/role-limits/" + roleNamed("Cashier"),
            cashier,
            limits("100", "null", "PIN", "null", "null"),
            "\"0\"");

    assertThat(list.statusCode()).isEqualTo(403);
    assertThat(change.statusCode()).isEqualTo(403);
  }

  @Test
  void anUnknownRoleIsNotFound() throws Exception {
    assertThat(
            send(
                    "PUT",
                    "/api/v1/role-limits/" + UUID.randomUUID(),
                    owner,
                    limits("5", "null", "PIN", "null", "null"),
                    "\"0\"")
                .statusCode())
        .isEqualTo(404);
  }

  // ---- Helpers --------------------------------------------------------------------------------

  static String limits(String pct, String discount, String above, String refund, String adjust) {
    return "{\"discountMaxPct\":\"%s\",\"discountMaxAmount\":%s,\"discountAbove\":\"%s\",\"refundMaxAmount\":%s,\"adjustMaxValue\":%s}"
        .formatted(pct, discount, above, refund, adjust);
  }

  static JsonNode find(JsonNode all, String name) {
    for (JsonNode one : all) {
      if (one.get("roleName").asString().equals(name)) {
        return one;
      }
    }
    throw new AssertionError("No role " + name + " in " + all);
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
