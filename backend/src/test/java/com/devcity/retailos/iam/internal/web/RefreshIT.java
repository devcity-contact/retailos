package com.devcity.retailos.iam.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.WebIntegrationTest;
import com.devcity.retailos.iam.internal.service.PasswordHasher;
import com.devcity.retailos.testdata.TestShop;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * AUTN-09 and AUTN-10, over HTTP with the application logged in as {@code retailos_app}: sign-in
 * sets the refresh cookie; {@code POST /api/v1/auth/refresh} trades it for a new access token and a
 * new cookie; a used one presented again revokes the family; only the admin web app's origin may
 * use it (another origin is refused by CORS, no origin by the refresh's own check); signing out
 * revokes the sign-in's tokens (AUTN-11); and CORS lets that origin send the cookie.
 */
class RefreshIT extends WebIntegrationTest {

  static final JsonMapper JSON = JsonMapper.builder().build();
  static final String PASSWORD = "Sigiriya rock at noon 7";
  static final String ADMIN = "http://localhost:5173";
  static final AtomicInteger ADDRESSES = new AtomicInteger();

  @Autowired PasswordHasher passwords;
  @Autowired JwtDecoder tokens;

  TestShop shop;

  @BeforeEach
  void aShop() {
    shop = TestShop.create(owner, "Refresh shop " + UUID.randomUUID(), "CMB01");
  }

  /** A person who can sign in, with the given permissions; their id and e-mail. */
  Map.Entry<UUID, String> person(String... permissions) {
    UUID user = shop.user("Ruwan Jayasuriya");
    shop.grant(user, shop.role("Role " + UUID.randomUUID(), permissions), null);
    String email = "r." + UUID.randomUUID() + "@refresh.test";
    owner
        .sql("update app_user set email = :email, password_hash = :hash where id = :id")
        .param("email", email)
        .param("hash", passwords.hash(PASSWORD))
        .param("id", user)
        .update();
    return Map.entry(user, email);
  }

  @Test
  void signInSetsAStrictHttpOnlyCookieForTheAuthPathsOnly() throws Exception {
    HttpResponse<String> signedIn = signIn(person("sale.create").getValue());

    String cookie = signedIn.headers().firstValue("Set-Cookie").orElseThrow();
    assertThat(cookie)
        .startsWith(RefreshCookie.NAME + "=")
        .contains("HttpOnly", "Secure", "SameSite=Strict", "Path=/api/v1/auth", "Max-Age=2592000");
    assertThat(signedIn.body()).doesNotContain(value(signedIn));
  }

  @Test
  void aRefreshGivesANewAccessTokenAndANewCookie() throws Exception {
    Map.Entry<UUID, String> person = person("sale.create");
    String first = value(signIn(person.getValue()));

    HttpResponse<String> refreshed = refresh(first, ADMIN);

    assertThat(refreshed.statusCode()).as(refreshed.body()).isEqualTo(200);
    JsonNode body = JSON.readTree(refreshed.body());
    assertThat(tokens.decode(body.get("accessToken").asString()).getSubject())
        .isEqualTo(person.getKey().toString());
    assertThat(value(refreshed)).isNotBlank().isNotEqualTo(first);
  }

  @Test
  void aUsedTokenPresentedAgainRevokesTheWholeFamily() throws Exception {
    String first = value(signIn(person("sale.create").getValue()));
    String second = value(refresh(first, ADMIN));

    HttpResponse<String> reused = refresh(first, ADMIN);

    assertThat(reused.statusCode()).isEqualTo(401);
    assertThat(code(reused)).isEqualTo("AUTH-001");
    assertThat(reused.headers().firstValue("Set-Cookie"))
        .hasValueSatisfying(c -> assertThat(c).contains("Max-Age=0"));
    assertThat(refresh(second, ADMIN).statusCode())
        .as("the newer token of the family")
        .isEqualTo(401);
  }

  @Test
  void onlyTheAdminAppsOriginMayUseTheCookie() throws Exception {
    String token = value(signIn(person("sale.create").getValue()));

    // No Origin: not a CORS request, so the refresh's own check refuses it.
    assertThat(code(refresh(token, null))).isEqualTo("AUTH-008");
    // Another site's Origin: CORS (filter 5) refuses it first, before the check.
    assertThat(refresh(token, "https://evil.example").statusCode()).isEqualTo(403);
    assertThat(refresh(token, ADMIN).statusCode()).as("still usable from the app").isEqualTo(200);
  }

  @Test
  void withoutACookieOrWithAnExpiredOneSignInIsNeeded() throws Exception {
    Map.Entry<UUID, String> person = person("sale.create");
    String token = value(signIn(person.getValue()));
    owner
        .sql("update refresh_token set expires_at = now() - interval '1 hour' where user_id = :id")
        .param("id", person.getKey())
        .update();

    assertThat(code(refresh(null, ADMIN))).isEqualTo("AUTH-001");
    assertThat(code(refresh(token, ADMIN))).isEqualTo("AUTH-001");
  }

  @Test
  void aTurnedOffPersonCantRefresh() throws Exception {
    Map.Entry<UUID, String> person = person("sale.create");
    String token = value(signIn(person.getValue()));
    owner
        .sql("update app_user set active = false where id = :id")
        .param("id", person.getKey())
        .update();

    assertThat(code(refresh(token, ADMIN))).isEqualTo("AUTH-001");
  }

  @Test
  void aSetupOnlySignInGetsNoRefreshCookie() throws Exception {
    HttpResponse<String> signedIn = signIn(person("tenant.settings").getValue());

    assertThat(signedIn.statusCode()).isEqualTo(200);
    assertThat(JSON.readTree(signedIn.body()).get("twoStepSetupRequired").asBoolean()).isTrue();
    assertThat(signedIn.headers().firstValue("Set-Cookie")).isEmpty();
  }

  @Test
  void signingOutRevokesTheSignInsTokensAndRemovesTheCookie() throws Exception {
    HttpResponse<String> signedIn = signIn(person("sale.create").getValue());
    String token = value(signedIn);

    HttpResponse<String> out = logout(access(signedIn), token, ADMIN);

    assertThat(out.statusCode()).isEqualTo(204);
    assertThat(out.headers().firstValue("Set-Cookie"))
        .hasValueSatisfying(c -> assertThat(c).contains("Max-Age=0"));
    assertThat(code(refresh(token, ADMIN))).isEqualTo("AUTH-001");
  }

  @Test
  void signingOutNeedsTheAdminAppsOriginAndAnAccessToken() throws Exception {
    HttpResponse<String> signedIn = signIn(person("sale.create").getValue());
    String token = value(signedIn);

    assertThat(code(logout(access(signedIn), token, null))).isEqualTo("AUTH-008");
    assertThat(logout(null, token, ADMIN).statusCode()).isEqualTo(401);
    assertThat(refresh(token, ADMIN).statusCode()).as("still signed in").isEqualTo(200);
  }

  @Test
  void signingOutWithSomeoneElsesCookieLeavesTheirSignInAlone() throws Exception {
    HttpResponse<String> nimal = signIn(person("sale.create").getValue());
    String kumarisToken = value(signIn(person("sale.create").getValue()));

    assertThat(logout(access(nimal), kumarisToken, ADMIN).statusCode()).isEqualTo(204);
    assertThat(logout(access(nimal), null, ADMIN).statusCode()).as("no cookie").isEqualTo(204);
    assertThat(refresh(kumarisToken, ADMIN).statusCode()).isEqualTo(200);
  }

  @Test
  void corsLetsTheAdminAppSendTheCookieAndNoOtherOrigin() throws Exception {
    HttpResponse<String> admin = preflight(ADMIN);
    HttpResponse<String> evil = preflight("https://evil.example");

    assertThat(admin.statusCode()).isEqualTo(200);
    assertThat(admin.headers().firstValue("Access-Control-Allow-Origin")).hasValue(ADMIN);
    assertThat(admin.headers().firstValue("Access-Control-Allow-Credentials")).hasValue("true");
    assertThat(evil.statusCode()).isEqualTo(403);
    assertThat(evil.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
  }

  // ---- HTTP -----------------------------------------------------------------------------------

  HttpResponse<String> signIn(String email) throws Exception {
    return send(
        request("/api/v1/auth/login")
            .header("Content-Type", "application/json")
            .POST(
                HttpRequest.BodyPublishers.ofString(
                    JSON.writeValueAsString(Map.of("email", email, "password", PASSWORD)))));
  }

  HttpResponse<String> refresh(String token, String origin) throws Exception {
    HttpRequest.Builder request =
        request("/api/v1/auth/refresh").POST(HttpRequest.BodyPublishers.noBody());
    if (token != null) {
      request.header("Cookie", RefreshCookie.NAME + "=" + token);
    }
    if (origin != null) {
      request.header("Origin", origin);
    }
    return send(request);
  }

  HttpResponse<String> logout(String accessToken, String token, String origin) throws Exception {
    HttpRequest.Builder request =
        request("/api/v1/auth/logout").POST(HttpRequest.BodyPublishers.noBody());
    if (accessToken != null) {
      request.header("Authorization", "Bearer " + accessToken);
    }
    if (token != null) {
      request.header("Cookie", RefreshCookie.NAME + "=" + token);
    }
    if (origin != null) {
      request.header("Origin", origin);
    }
    return send(request);
  }

  static String access(HttpResponse<String> signedIn) {
    return JSON.readTree(signedIn.body()).get("accessToken").asString();
  }

  HttpResponse<String> preflight(String origin) throws Exception {
    return send(
        request("/api/v1/auth/refresh")
            .header("Origin", origin)
            .header("Access-Control-Request-Method", "POST")
            .method("OPTIONS", HttpRequest.BodyPublishers.noBody()));
  }

  HttpRequest.Builder request(String path) {
    int n = ADDRESSES.incrementAndGet();
    return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
        .header("Accept", "application/json")
        .header("X-Forwarded-For", "198.18." + (n / 250) + "." + (n % 250 + 1));
  }

  static HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
  }

  /** The refresh token in the answer's cookie. */
  static String value(HttpResponse<String> response) {
    Optional<String> cookie =
        response.headers().allValues("Set-Cookie").stream()
            .filter(c -> c.startsWith(RefreshCookie.NAME + "=") && !c.contains("Max-Age=0"))
            .findFirst();
    assertThat(cookie).as("a refresh cookie in %s", response.body()).isPresent();
    String pair = cookie.get().split(";", 2)[0];
    return pair.substring(pair.indexOf('=') + 1);
  }

  static String code(HttpResponse<String> response) {
    return JSON.readTree(response.body()).get("code").asString();
  }
}
