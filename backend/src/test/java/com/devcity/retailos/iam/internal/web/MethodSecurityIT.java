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
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * AUTZ-04, over HTTP with the application logged in as {@code retailos_app}: {@code @PreAuthorize}
 * with {@code hasPermission} checks the permission where the endpoint needs it, through the
 * person's roles and their branches; a refusal is 403 AUTH-003 naming the permission.
 */
class MethodSecurityIT extends WebIntegrationTest {

  /** Endpoints that need a permission in every branch, in one branch, and in any branch. */
  @TestConfiguration
  static class Probe {

    @RestController
    static class Guarded {

      @GetMapping("/api/v1/test-authz/owner")
      @PreAuthorize("hasPermission('*', 'user.manage')")
      public String owner() {
        return "\"ok\"";
      }

      @GetMapping("/api/v1/test-authz/branches/{branchId}")
      @PreAuthorize("hasPermission(#branchId, 'sale.discount.override')")
      public String branch(@PathVariable UUID branchId) {
        return "\"ok\"";
      }

      @GetMapping("/api/v1/test-authz/anywhere")
      @PreAuthorize("hasPermission('any', 'report.view')")
      public String anywhere() {
        return "\"ok\"";
      }
    }
  }

  static final JsonMapper JSON = JsonMapper.builder().build();

  @Autowired AccessTokens tokens;

  TestShop shop;
  UUID colombo;
  UUID kandy;
  String owner;
  String manager;
  String cashier;

  @BeforeEach
  void aShopWithThreePeople() {
    shop = TestShop.create(owner(), "Authz shop " + UUID.randomUUID(), "CMB01");
    colombo = shop.branch();
    kandy = shop.branch("KDY01");
    owner =
        tokenFor(
            person(
                shop.role("Owner", "user.manage", "sale.discount.override", "report.view"), null));
    manager =
        tokenFor(person(shop.role("Manager", "sale.discount.override", "report.view"), colombo));
    cashier = tokenFor(person(shop.role("Cashier", "sale.create"), null));
  }

  static org.springframework.jdbc.core.simple.JdbcClient owner() {
    return WebIntegrationTest.owner;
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

  @Test
  void anOwnerLevelPermissionNeedsEveryBranch() throws Exception {
    assertThat(get("/api/v1/test-authz/owner", owner).statusCode()).isEqualTo(200);

    HttpResponse<String> refused = get("/api/v1/test-authz/owner", manager);
    assertThat(refused.statusCode()).isEqualTo(403);
    JsonNode problem = JSON.readTree(refused.body());
    assertThat(problem.get("code").asString()).isEqualTo("AUTH-003");
    assertThat(problem.get("detail").asString()).contains("user.manage");
  }

  @Test
  void aBranchManagerActsInTheirBranchOnly() throws Exception {
    assertThat(get("/api/v1/test-authz/branches/" + colombo, manager).statusCode()).isEqualTo(200);
    HttpResponse<String> elsewhere = get("/api/v1/test-authz/branches/" + kandy, manager);
    assertThat(elsewhere.statusCode()).isEqualTo(403);
    assertThat(JSON.readTree(elsewhere.body()).get("detail").asString())
        .contains("sale.discount.override");
    assertThat(get("/api/v1/test-authz/branches/" + kandy, owner).statusCode()).isEqualTo(200);
  }

  @Test
  void aCashierIsRefusedWhatTheirRoleDoesntGrant() throws Exception {
    assertThat(get("/api/v1/test-authz/anywhere", manager).statusCode()).isEqualTo(200);
    HttpResponse<String> refused = get("/api/v1/test-authz/anywhere", cashier);
    assertThat(refused.statusCode()).isEqualTo(403);
    assertThat(JSON.readTree(refused.body()).get("code").asString()).isEqualTo("AUTH-003");
  }

  HttpResponse<String> get(String path, String token) throws Exception {
    HttpRequest request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Accept", "application/json")
            .header("Authorization", "Bearer " + token)
            .build();
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
  }
}
