package com.devcity.retailos.iam.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.IntegrationTest;
import com.devcity.retailos.iam.internal.service.AccessTokens;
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
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * AUTN-05, through the whole application over HTTP: an {@code /api} request without a token, or
 * with a bad one, gets {@code 401 AUTH-001} as Problem Details with {@code WWW-Authenticate:
 * Bearer}; with a valid token it reaches the controller as the {@link SignedInUser}; the JWKS needs
 * no token; and paths outside {@code /api} and {@code /sync} are not this chain's.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ApiSecurityIT extends IntegrationTest {

  /** A stand-in for any endpoint that needs a signed-in user. */
  @TestConfiguration
  static class Probe {

    @RestController
    static class Me {
      @GetMapping("/api/v1/test-me")
      Map<String, Object> me(@AuthenticationPrincipal SignedInUser user) {
        return Map.of("user", user.userId(), "tenant", user.tenantId(), "ver", user.tokenVersion());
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
    UUID user = UUID.randomUUID();
    UUID shop = UUID.randomUUID();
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
