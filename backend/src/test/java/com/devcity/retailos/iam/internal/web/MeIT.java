package com.devcity.retailos.iam.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.WebIntegrationTest;
import com.devcity.retailos.iam.internal.service.AccessTokens;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * ADMA-01, over HTTP: {@code GET /api/v1/me} gives any signed-in person their own name, e-mail,
 * shop and branches, which the admin app needs after a silent refresh. A register's own token and a
 * token that only sets up two-step sign-in get nothing.
 */
class MeIT extends WebIntegrationTest {

  static final JsonMapper JSON = JsonMapper.builder().build();

  @Autowired AccessTokens tokens;

  TestShop shop;
  UUID kandy;

  @BeforeEach
  void aShopWithTwoBranches() {
    shop = TestShop.create(owner, "Me shop " + UUID.randomUUID(), "CMB01");
    kandy = shop.branch("KDY01");
  }

  /** A person with an e-mail and a role with the given permissions, in one branch or all (null). */
  UUID person(String name, UUID branch, String... permissions) {
    UUID user = shop.user(name);
    shop.grant(user, shop.role("Role " + UUID.randomUUID(), permissions), branch);
    owner
        .sql("update app_user set email = :email where id = :id")
        .param("email", name.toLowerCase().replace(' ', '.') + "." + user + "@me.test")
        .param("id", user)
        .update();
    return user;
  }

  /** A token with the person's current token version: giving them a role raised it (AUTN-12). */
  String tokenFor(UUID user) {
    int version =
        owner
            .sql("select token_version from app_user where id = :id")
            .param("id", user)
            .query(Integer.class)
            .single();
    return tokens
        .issue(new AccessTokens.Subject(user, shop.tenant(), null, null, List.of(), version))
        .value();
  }

  @Test
  void aCashierSeesTheirOwnProfileWithTheirBranch() throws Exception {
    UUID cashier = person("Kumari Silva", kandy, "sale.create");

    JsonNode me = json(get(tokenFor(cashier), null), 200);

    assertThat(me.get("id").asString()).isEqualTo(cashier.toString());
    assertThat(me.get("fullName").asString()).isEqualTo("Kumari Silva");
    assertThat(me.get("email").asString()).startsWith("kumari.silva.").endsWith("@me.test");
    assertThat(me.get("tenantId").asString()).isEqualTo(shop.tenant().toString());
    assertThat(me.get("branches")).hasSize(1);
    assertThat(me.get("branches").get(0).get("code").asString()).isEqualTo("KDY01");
    assertThat(me.get("branches").get(0).get("id").asString()).isEqualTo(kandy.toString());
  }

  @Test
  void itListsTheRolesAndWhereEachPermissionHolds() throws Exception {
    UUID person = person("Dilini Perera", kandy, "sale.create", "report.view");
    shop.grant(person, shop.role("Back office", "report.view", "user.manage"), null);

    JsonNode me = json(get(tokenFor(person), null), 200);

    // By name: "Back office" for every branch, then person()'s own "Role …" in Kandy.
    JsonNode backOffice = me.get("roles").get(0);
    JsonNode inKandy = me.get("roles").get(1);
    assertThat(me.get("roles")).hasSize(2);
    assertThat(backOffice.get("name").asString()).isEqualTo("Back office");
    assertThat(backOffice.path("branchId").isNull() || backOffice.path("branchId").isMissingNode())
        .isTrue();
    assertThat(inKandy.get("name").asString()).startsWith("Role ");
    assertThat(inKandy.get("branchId").asString()).isEqualTo(kandy.toString());
    assertThat(me.get("permissions").valueStream().map(p -> p.get("permission").asString()))
        .containsExactly("report.view", "sale.create", "user.manage");
    JsonNode saleCreate = me.get("permissions").get(1);
    assertThat(saleCreate.get("allBranches").asBoolean()).isFalse();
    assertThat(saleCreate.get("branchIds").valueStream().map(JsonNode::asString))
        .containsExactly(kandy.toString());
    assertThat(me.get("permissions").get(0).get("allBranches").asBoolean())
        .as("report.view: in Kandy and for every branch, so every branch")
        .isTrue();
  }

  @Test
  void aRoleForEveryBranchSeesThemAllInCodeOrder() throws Exception {
    UUID manager = person("Malini Perera", null, "user.manage");

    JsonNode me = json(get(tokenFor(manager), null), 200);

    assertThat(me.get("branches").valueStream().map(b -> b.get("code").asString()))
        .containsExactly("CMB01", "KDY01");
  }

  @Test
  void theAnswerIsNeverCached() throws Exception {
    HttpResponse<String> response = get(tokenFor(person("Nimal Fernando", null)), null);

    assertThat(response.headers().firstValue("Cache-Control")).hasValue("no-store");
  }

  @Test
  void withoutATokenItIsRefused() throws Exception {
    HttpResponse<String> response = get(null, null);

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(code(response)).isEqualTo("AUTH-001");
  }

  @Test
  void aRegistersOwnTokenHasNoPersonToShow() throws Exception {
    UUID device =
        owner
            .sql(
                "insert into device (tenant_id, register_id, platform, public_key, app_version)"
                    + " values (:t, :r, 'WINDOWS', 'key', '1.5.0') returning id")
            .param("t", shop.tenant())
            .param("r", shop.register())
            .query(UUID.class)
            .single();
    String register = tokens.issueForDevice(shop.tenant(), shop.branch(), device).value();

    HttpResponse<String> response = get(register, device);

    assertThat(response.statusCode()).isEqualTo(403);
    assertThat(code(response)).isEqualTo("AUTH-013");
  }

  @Test
  void aTokenForTwoStepSetupOnlyIsRefused() throws Exception {
    UUID shopOwner = person("Sunil Fernando", null, "tenant.settings");
    String setupOnly =
        tokens
            .issue(
                new AccessTokens.Subject(shopOwner, shop.tenant(), null, null, List.of(), 0, true))
            .value();

    HttpResponse<String> response = get(setupOnly, null);

    assertThat(response.statusCode()).isEqualTo(403);
    assertThat(code(response)).isEqualTo("AUTH-007");
  }

  @Test
  void someoneNoLongerActiveIsAskedToSignInAgain() throws Exception {
    UUID gone = person("Ruwan Jayasuriya", null);
    String token = tokenFor(gone);
    owner.sql("update app_user set active = false where id = :id").param("id", gone).update();

    HttpResponse<String> response = get(token, null);

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(code(response)).isEqualTo("AUTH-001");
  }

  HttpResponse<String> get(String token, UUID device) throws Exception {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/me"))
            .header("Accept", "application/json")
            .GET();
    if (token != null) {
      request.header("Authorization", "Bearer " + token);
    }
    if (device != null) {
      request.header("X-Device-Id", device.toString());
    }
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
  }

  static JsonNode json(HttpResponse<String> response, int status) {
    assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
    return JSON.readTree(response.body());
  }

  static String code(HttpResponse<String> response) {
    return JSON.readTree(response.body()).get("code").asString();
  }
}
