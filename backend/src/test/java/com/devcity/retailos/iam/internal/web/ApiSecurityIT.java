package com.devcity.retailos.iam.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.IntegrationTest;
import com.devcity.retailos.iam.internal.service.AccessTokens;
import com.devcity.retailos.platform.web.RequestContext;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * AUTN-05, through the whole application over HTTP: an {@code /api} request without a token, or
 * with a bad one, gets {@code 401 AUTH-001} as Problem Details with {@code WWW-Authenticate:
 * Bearer}; with a valid token it reaches the controller as the {@link SignedInUser}; the JWKS needs
 * no token; paths outside {@code /api} and {@code /sync} are not this chain's; and the token's shop
 * reaches the request context and the database's row-level security, whatever the URL says
 * (TNT-01); a suspended shop gets {@code 403 TEN-001} and an unknown one {@code 401} (TNT-04).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ApiSecurityIT extends IntegrationTest {

  /** A stand-in for any endpoint that needs a signed-in user. */
  @TestConfiguration
  static class Probe {

    @RestController
    static class Me {

      private final JdbcClient jdbc;
      private final PlatformTransactionManager transactions;

      Me(JdbcClient jdbc, PlatformTransactionManager transactions) {
        this.jdbc = jdbc;
        this.transactions = transactions;
      }

      @GetMapping("/api/v1/test-me")
      Map<String, Object> me(@AuthenticationPrincipal SignedInUser user) {
        return Map.of("user", user.userId(), "tenant", user.tenantId(), "ver", user.tokenVersion());
      }

      /** What the request context and the database see as the shop (TNT-01, TNT-02). */
      @GetMapping("/api/v1/test-shop")
      Map<String, Object> shop() {
        RequestContext context = RequestContext.current().orElseThrow();
        String database =
            new TransactionTemplate(transactions)
                .execute(status ->
                    jdbc.sql("select current_setting('app.tenant_id', true)")
                        .query(String.class)
                        .single());
        return Map.of("context", String.valueOf(context.tenantId()), "database", database);
      }
    }
  }

  static final JsonMapper JSON = JsonMapper.builder().build();

  @LocalServerPort int port;

  @Autowired AccessTokens tokens;

  @Test
  void withoutATokenTheAnswerIsSignInRequired() throws Exception {
    HttpResponse<String> response = get("/api/v1/test-me", null);

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(response.headers().firstValue("WWW-Authenticate")).hasValue("Bearer");
    assertThat(response.headers().firstValue("Content-Type"))
        .hasValueSatisfying(type -> assertThat(type).startsWith("application/problem+json"));
    JsonNode problem = JSON.readTree(response.body());
    assertThat(problem.get("code").asString()).isEqualTo("AUTH-001");
    assertThat(problem.get("status").asInt()).isEqualTo(401);
  }

  @Test
  void aBadTokenIsRefusedWithoutSayingWhy() throws Exception {
    HttpResponse<String> response = get("/api/v1/test-me", "not.a.token");

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(response.headers().firstValue("WWW-Authenticate"))
        .hasValue("Bearer error=\"invalid_token\"");
    assertThat(JSON.readTree(response.body()).get("code").asString()).isEqualTo("AUTH-001");
  }

  @Test
  void aValidTokenReachesTheControllerAsTheSignedInUser() throws Exception {
    UUID shop = newShop("Signed-in shop");
    UUID user = person(shop, 2);
    String token =
        tokens.issue(new AccessTokens.Subject(user, shop, null, null, List.of(), 2)).value();

    HttpResponse<String> response = get("/api/v1/test-me", token);

    assertThat(response.statusCode()).isEqualTo(200);
    JsonNode me = JSON.readTree(response.body());
    assertThat(me.get("user").asString()).isEqualTo(user.toString());
    assertThat(me.get("tenant").asString()).isEqualTo(shop.toString());
    assertThat(me.get("ver").asInt()).isEqualTo(2);
  }

  @Test
  void theShopComesFromTheTokenAllTheWayToTheDatabase() throws Exception {
    UUID shop = newShop("Token shop");
    String token =
        tokens
            .issue(new AccessTokens.Subject(person(shop, 0), shop, null, null, List.of(), 0))
            .value();

    // A shop named in the URL changes nothing: only the signed token counts (TNT-01).
    HttpResponse<String> response = get("/api/v1/test-shop?tenantId=" + UUID.randomUUID(), token);

    assertThat(response.statusCode()).isEqualTo(200);
    JsonNode seen = JSON.readTree(response.body());
    assertThat(seen.get("context").asString()).isEqualTo(shop.toString());
    assertThat(seen.get("database").asString()).isEqualTo(shop.toString());
  }

  @Test
  void aSuspendedShopIsRefusedWithTen001() throws Exception {
    UUID shop = newShop("Suspended shop");
    jdbc.sql("update tenant set status = 'SUSPENDED' where id = :id").param("id", shop).update();

    HttpResponse<String> response = get("/api/v1/test-me", tokenFor(shop));

    assertThat(response.statusCode()).isEqualTo(403);
    JsonNode problem = JSON.readTree(response.body());
    assertThat(problem.get("code").asString()).isEqualTo("TEN-001");
    assertThat(problem.get("status").asInt()).isEqualTo(403);
  }

  @Test
  void aLockedShopStillGetsThrough() throws Exception {
    UUID shop = newShop("Locked shop");
    jdbc.sql("update tenant set status = 'LOCKED' where id = :id").param("id", shop).update();

    assertThat(get("/api/v1/test-me", tokenFor(shop)).statusCode()).isEqualTo(200);
  }

  @Test
  void aTokenForAShopThatDoesNotExistIsRefused() throws Exception {
    String token =
        tokens
            .issue(
                new AccessTokens.Subject(
                    UUID.randomUUID(), UUID.randomUUID(), null, null, List.of(), 0))
            .value();
    HttpResponse<String> response = get("/api/v1/test-me", token);

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(response.headers().firstValue("WWW-Authenticate"))
        .hasValue("Bearer error=\"invalid_token\"");
    assertThat(JSON.readTree(response.body()).get("code").asString()).isEqualTo("AUTH-001");
  }

  /** A token for a person of the shop, with their token version (AUTN-12). */
  String tokenFor(UUID shop) {
    return tokens
        .issue(new AccessTokens.Subject(person(shop, 0), shop, null, null, List.of(), 0))
        .value();
  }

  /** A person of the shop whose token version is {@code version}, written by the owner login. */
  UUID person(UUID shop, int version) {
    return jdbc.sql(
            "insert into app_user (tenant_id, full_name, token_version) values (:t, 'Test person',"
                + " :v) returning id")
        .param("t", shop)
        .param("v", version)
        .query(UUID.class)
        .single();
  }

  @Test
  void theEleventhSignInRequestInAMinuteGets429() throws Exception {
    // Nothing answers at the login path yet (AUTN-07); the limit applies before any handler.
    for (int i = 1; i <= 10; i++) {
      assertThat(post("/api/v1/auth/login").statusCode()).as("request %d", i).isNotEqualTo(429);
    }

    HttpResponse<String> refused = post("/api/v1/auth/login");

    assertThat(refused.statusCode()).isEqualTo(429);
    assertThat(refused.headers().firstValue("Retry-After")).hasValue("60");
    assertThat(JSON.readTree(refused.body()).get("code").asString()).isEqualTo("REQ-008");
  }

  @Test
  void aUserCallingFasterThan300AMinuteGets429() throws Exception {
    String token = tokenFor(newShop("Busy shop"));
    int allowed = 0;
    HttpResponse<String> response = null;
    // 300 at once, then the bucket refills 5 a second: a quick loop runs out well before 400.
    for (int i = 0; i < 400; i++) {
      response = get("/api/v1/test-me", token);
      if (response.statusCode() != 200) {
        break;
      }
      allowed++;
    }

    assertThat(allowed).isGreaterThanOrEqualTo(300);
    assertThat(response.statusCode()).isEqualTo(429);
    assertThat(response.headers().firstValue("Retry-After")).hasValue("1");
    assertThat(JSON.readTree(response.body()).get("code").asString()).isEqualTo("REQ-008");
  }

  HttpResponse<String> post(String path) throws Exception {
    HttpRequest request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{}"))
            .build();
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
  }

  @Test
  void theJwksNeedsNoToken() throws Exception {
    HttpResponse<String> response = get("/api/v1/.well-known/jwks.json", null);

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(JSON.readTree(response.body()).get("keys")).isNotEmpty();
  }

  @Test
  void pathsOutsideTheApiAreNotThisChains() throws Exception {
    assertThat(get("/v3/api-docs/api", null).statusCode()).isEqualTo(200);
  }

  HttpResponse<String> get(String path, String token) throws Exception {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Accept", "application/json");
    if (token != null) {
      request.header("Authorization", "Bearer " + token);
    }
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
  }
}
