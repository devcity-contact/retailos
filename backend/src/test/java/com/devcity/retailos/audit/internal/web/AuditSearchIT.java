package com.devcity.retailos.audit.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.WebIntegrationTest;
import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.iam.internal.service.AccessTokens;
import com.devcity.retailos.platform.web.RequestContext;
import com.devcity.retailos.testdata.TestShop;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * AUDT-04 over HTTP, with the application logged in as {@code retailos_app}: searching a shop's
 * audit log, its filters and pages, and who may.
 */
class AuditSearchIT extends WebIntegrationTest {

  static final JsonMapper JSON = JsonMapper.builder().build();
  static final Instant EARLY = Instant.parse("2026-12-01T08:00:00Z");

  @Autowired AccessTokens tokens;
  @Autowired AuditApi audit;
  @Autowired PlatformTransactionManager transactionManager;

  TestShop shop;
  UUID colombo;
  UUID owner;
  UUID manager;
  UUID role;
  String ownerToken;

  @BeforeEach
  void aShopWithFourEntries() {
    shop =
        TestShop.create(
            WebIntegrationTest.owner, "Audit search shop " + UUID.randomUUID(), "CMB01");
    colombo = shop.branch();
    owner = person("Owner", null, "audit.view", "user.manage");
    manager = person("Manager", null, "user.manage");
    role = UUID.randomUUID();
    write(owner, AuditEntry.of("role.created", "role", role).after(Map.of("name", "Till")));
    write(
        owner,
        AuditEntry.of("role.changed", "role", role)
            .before(Map.of("name", "Till"))
            .after(Map.of("name", "Till team")));
    write(manager, AuditEntry.of("user.deactivated", "app_user", owner));
    // As a register would record it offline: it happened before the others.
    write(
        manager,
        AuditEntry.of("sign_in.failed", "app_user", manager).reason("wrong password").at(EARLY));
    ownerToken = tokenFor(owner);
  }

  @Test
  void theNewestRecordedComeFirstWithTheirStateAsJson() throws Exception {
    JsonNode page = get("/api/v1/audit", ownerToken, 200);

    assertThat(actions(page))
        .containsExactly("sign_in.failed", "user.deactivated", "role.changed", "role.created");
    JsonNode changed = page.get("items").get(2);
    assertThat(changed.get("before").get("name").asString()).isEqualTo("Till");
    assertThat(changed.get("after").get("name").asString()).isEqualTo("Till team");
    assertThat(changed.get("actorId").asString()).isEqualTo(owner.toString());
    assertThat(page.get("items").get(0).get("reason").asString()).isEqualTo("wrong password");
    assertThat(page.get("items").get(0).get("occurredAt").asString())
        .isEqualTo("2026-12-01T08:00:00.000Z");
  }

  @Test
  void eachFilterNarrowsIt() throws Exception {
    assertThat(actions(get("/api/v1/audit?entity=role", ownerToken, 200)))
        .containsExactly("role.changed", "role.created");
    assertThat(actions(get("/api/v1/audit?entityId=" + role, ownerToken, 200)))
        .containsExactly("role.changed", "role.created");
    assertThat(actions(get("/api/v1/audit?actorId=" + manager, ownerToken, 200)))
        .containsExactly("sign_in.failed", "user.deactivated");
    assertThat(actions(get("/api/v1/audit?action=role.changed", ownerToken, 200)))
        .containsExactly("role.changed");
    assertThat(
            actions(
                get(
                    "/api/v1/audit?from=2026-11-30T00:00:00Z&to=2026-12-02T00:00:00Z",
                    ownerToken,
                    200)))
        .containsExactly("sign_in.failed");
  }

  @Test
  void itPagesAndSortsByWhenThingsHappened() throws Exception {
    JsonNode first = get("/api/v1/audit?limit=2", ownerToken, 200);
    JsonNode second =
        get("/api/v1/audit?limit=2&cursor=" + first.get("nextCursor").asString(), ownerToken, 200);

    assertThat(actions(first)).containsExactly("sign_in.failed", "user.deactivated");
    assertThat(actions(second)).containsExactly("role.changed", "role.created");
    assertThat(actions(get("/api/v1/audit?sort=occurredAt", ownerToken, 200)).getFirst())
        .as("the offline entry happened first")
        .isEqualTo("sign_in.failed");
  }

  @Test
  void aRangeEndingBeforeItStartsOrABadTimeIsRefused() throws Exception {
    JsonNode backwards =
        get("/api/v1/audit?from=2026-12-02T00:00:00Z&to=2026-12-01T00:00:00Z", ownerToken, 400);
    assertThat(backwards.get("errors").get(0).get("field").asString()).isEqualTo("to");
    get("/api/v1/audit?from=yesterday", ownerToken, 400);
  }

  @Test
  void aCashierOrABranchOnlyViewerIsRefused() throws Exception {
    String cashier = tokenFor(person("Cashier", null, "sale.create"));
    String branchOnly = tokenFor(person("Branch auditor", colombo, "audit.view"));

    assertThat(get("/api/v1/audit", cashier, 403).get("code").asString()).isEqualTo("AUTH-003");
    JsonNode refused = get("/api/v1/audit", branchOnly, 403);
    assertThat(refused.get("detail").asString()).contains("audit.view");
  }

  // ---- Helpers --------------------------------------------------------------------------------

  static List<String> actions(JsonNode page) {
    List<String> actions = new ArrayList<>();
    page.get("items").forEach(entry -> actions.add(entry.get("action").asString()));
    return actions;
  }

  UUID person(String name, UUID branch, String... permissions) {
    UUID user = shop.user(name + " " + UUID.randomUUID());
    shop.grant(user, shop.role(name + " role " + UUID.randomUUID(), permissions), branch);
    return user;
  }

  void write(UUID actor, AuditEntry entry) {
    RequestContext.forBackgroundWork(shop.tenant())
        .signedIn(shop.tenant(), actor, null)
        .run(() ->
            new TransactionTemplate(transactionManager)
                .executeWithoutResult(status -> audit.record(entry)));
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

  JsonNode get(String path, String token, int status) throws Exception {
    HttpRequest request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Accept", "application/json")
            .header("Authorization", "Bearer " + token)
            .build();
    try (HttpClient client = HttpClient.newHttpClient()) {
      HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
      assertThat(response.statusCode()).as(path + ": " + response.body()).isEqualTo(status);
      return JSON.readTree(response.body());
    }
  }
}
