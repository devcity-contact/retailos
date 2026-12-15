package com.devcity.retailos.iam.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.WebIntegrationTest;
import com.devcity.retailos.iam.internal.service.AccessTokens;
import com.devcity.retailos.iam.internal.service.PasswordHasher;
import com.devcity.retailos.iam.internal.service.SigningKeys;
import com.devcity.retailos.platform.config.RetailOsProperties;
import com.devcity.retailos.platform.time.BusinessCalendar;
import com.devcity.retailos.testdata.TestShop;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * AUTN-17, over HTTP with the whole application: what an attacker would try against sign-in, with
 * the answers it must get. The rest of AUTN-17's list is covered where each part was built: signing
 * in (SignInIT), two-step sign-in and its codes used once (TwoStepIT), refresh rotation and reuse
 * detection (RefreshIT), lockouts (RateLimiterTest, SignInIT, PinIT), and token checks one by one
 * (TokenCheckTest).
 */
class AuthenticationAttacksIT extends WebIntegrationTest {

  static final JsonMapper JSON = JsonMapper.builder().build();
  static final String PASSWORD = "Sigiriya rock at dawn 42";
  static final String ADMIN = "http://localhost:5173";
  static final AtomicInteger ADDRESSES = new AtomicInteger();

  @Autowired AccessTokens tokens;
  @Autowired SigningKeys keys;
  @Autowired RetailOsProperties properties;
  @Autowired PasswordHasher passwords;

  TestShop shop;
  UUID user;
  String email;

  @BeforeEach
  void aShopWithAPerson() {
    shop = TestShop.create(owner, "Attack shop " + UUID.randomUUID(), "CMB01");
    user = shop.user("Nimal Perera");
    shop.grant(user, shop.role("Till", "sale.create"), null);
    email = "a." + UUID.randomUUID() + "@attacks.test";
    owner
        .sql("update app_user set email = :email, password_hash = :hash where id = :id")
        .param("email", email)
        .param("hash", passwords.hash(PASSWORD))
        .param("id", user)
        .update();
  }

  // ---- Forged access tokens ---------------------------------------------------------------------

  @Test
  void everyForgedTokenGetsTheSameAnswerAsNone() throws Exception {
    String valid = token(Instant.now());
    assertThat(get("/api/v1/permissions", valid).statusCode()).isEqualTo(200);
    JsonNode none = JSON.readTree(get("/api/v1/permissions", null).body());

    SoftAssertions softly = new SoftAssertions();
    for (Map.Entry<String, String> forged : forgeries(valid).entrySet()) {
      HttpResponse<String> response = get("/api/v1/permissions", forged.getValue());
      softly.assertThat(response.statusCode()).as(forged.getKey()).isEqualTo(401);
      JsonNode problem = JSON.readTree(response.body());
      softly.assertThat(problem.get("code").asString()).as(forged.getKey()).isEqualTo("AUTH-001");
      // The same words as for no token at all: nothing says what was wrong with it.
      softly.assertThat(problem.get("title")).as(forged.getKey()).isEqualTo(none.get("title"));
      softly.assertThat(problem.get("detail")).as(forged.getKey()).isEqualTo(none.get("detail"));
    }
    softly.assertAll();
  }

  /** Each kind of forged or misused access token, by name. */
  Map<String, String> forgeries(String valid) throws Exception {
    String[] parts = valid.split("\\.");
    Base64.Encoder base64 = Base64.getUrlEncoder().withoutPadding();
    String payload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);

    Map<String, String> forged = new LinkedHashMap<>();
    forged.put("expired an hour ago", token(Instant.now().minus(Duration.ofHours(1))));
    forged.put("signed with another key", tokenSignedWith(new SigningKeys("", "", properties)));
    forged.put(
        "another shop written into a signed token",
        parts[0]
            + "."
            + base64.encodeToString(
                payload
                    .replace(shop.tenant().toString(), UUID.randomUUID().toString())
                    .getBytes(StandardCharsets.UTF_8))
            + "."
            + parts[2]);
    forged.put(
        "alg none, no signature",
        base64.encodeToString("{\"alg\":\"none\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8))
            + "."
            + parts[1]
            + ".");
    forged.put("HS256 keyed with the published public key", hs256WithThePublicKey());
    forged.put("issued by someone else", signed(claims().issuer("someone-else")));
    forged.put("without its shop", signed(claims().issuer(AccessTokens.ISSUER).claim("tid", null)));
    forged.put(
        "a refresh token instead", shop.tenant() + "." + base64.encodeToString(new byte[32]));
    forged.put("not a token at all", "hello");
    return forged;
  }

  String token(Instant now) {
    return new AccessTokens(
            keys,
            new BusinessCalendar(Clock.fixed(now, ZoneOffset.UTC), ZoneId.of("Asia/Colombo")),
            Duration.ofMinutes(10))
        .issue(new AccessTokens.Subject(user, shop.tenant(), null, null, List.of(), version()))
        .value();
  }

  String tokenSignedWith(SigningKeys other) {
    return new AccessTokens(
            other,
            new BusinessCalendar(Clock.systemUTC(), ZoneId.of("Asia/Colombo")),
            Duration.ofMinutes(10))
        .issue(new AccessTokens.Subject(user, shop.tenant(), null, null, List.of(), version()))
        .value();
  }

  JWTClaimsSet.Builder claims() {
    return new JWTClaimsSet.Builder()
        .subject(user.toString())
        .jwtID(UUID.randomUUID().toString())
        .issueTime(new Date())
        .expirationTime(Date.from(Instant.now().plusSeconds(600)))
        .claim("tid", shop.tenant().toString())
        .claim("roles", List.of())
        .claim("ver", version());
  }

  String signed(JWTClaimsSet.Builder claims) throws Exception {
    SignedJWT jwt =
        new SignedJWT(
            new JWSHeader.Builder(JWSAlgorithm.ES256).keyID(keys.signingKey().getKeyID()).build(),
            claims.build());
    jwt.sign(new ECDSASigner(keys.signingKey()));
    return jwt.serialize();
  }

  /** The classic algorithm confusion: an HMAC keyed with what the JWKS publishes. */
  String hs256WithThePublicKey() throws Exception {
    byte[] published =
        keys.signingKey().toPublicJWK().toJSONString().getBytes(StandardCharsets.UTF_8);
    SignedJWT jwt =
        new SignedJWT(
            new JWSHeader.Builder(JWSAlgorithm.HS256).keyID(keys.signingKey().getKeyID()).build(),
            claims().issuer(AccessTokens.ISSUER).build());
    jwt.sign(new MACSigner(published));
    return jwt.serialize();
  }

  int version() {
    return owner
        .sql("select token_version from app_user where id = :id")
        .param("id", user)
        .query(Integer.class)
        .single();
  }

  // ---- Guessing two-step codes ------------------------------------------------------------------

  @Test
  void guessingTwoStepCodesWithTheRightPasswordLocksTheAccount() throws Exception {
    byte[] secret = turnOnTwoStep();
    String wrong = TwoStepIT.other(secret, TwoStepIT.step());

    for (int i = 1; i <= 11; i++) {
      HttpResponse<String> guess = signIn(Map.of("totpCode", wrong));
      assertThat(guess.statusCode()).as("guess %d", i).isEqualTo(401);
      assertThat(JSON.readTree(guess.body()).get("code").asString()).isEqualTo("AUTH-004");
    }

    // Locked: even the right code is refused until the lockout ends.
    HttpResponse<String> locked =
        signIn(Map.of("totpCode", TwoStepIT.totp(secret, TwoStepIT.step())));
    assertThat(locked.statusCode()).isEqualTo(429);
    assertThat(locked.headers().firstValue("Retry-After")).isPresent();
    assertThat(JSON.readTree(locked.body()).get("code").asString()).isEqualTo("REQ-008");
  }

  /** Sets up two-step sign-in through the API, as the person would; its secret. */
  byte[] turnOnTwoStep() throws Exception {
    String token = JSON.readTree(signIn(Map.of()).body()).get("accessToken").asString();
    byte[] secret =
        TwoStepIT.base32(
            JSON.readTree(post("/api/v1/auth/mfa/setup", token, null).body())
                .get("secret")
                .asString());
    HttpResponse<String> confirmed =
        post(
            "/api/v1/auth/mfa/confirm",
            token,
            "{\"code\": \"" + TwoStepIT.totp(secret, TwoStepIT.step()) + "\"}");
    assertThat(confirmed.statusCode()).as(confirmed.body()).isEqualTo(200);
    return secret;
  }

  HttpResponse<String> post(String path, String token, String body) throws Exception {
    return send(
        request(path)
            .header("Authorization", "Bearer " + token)
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body == null ? "" : body)));
  }

  // ---- Tampered refresh cookies -----------------------------------------------------------------

  @Test
  void aTamperedRefreshCookieIsRefusedAndLeavesTheRealOneWorking() throws Exception {
    HttpResponse<String> signedIn = signIn(Map.of());
    assertThat(signedIn.statusCode()).as(signedIn.body()).isEqualTo(200);
    String real = cookieValue(signedIn);
    String secret = real.substring(real.indexOf('.') + 1);
    String otherShop =
        owner
            .sql("insert into tenant (name) values ('Another shop') returning id")
            .query(UUID.class)
            .single()
            .toString();

    Map<String, String> tampered = new LinkedHashMap<>();
    tampered.put("not a token", "hello");
    tampered.put("this shop, a made-up secret", shop.tenant() + "." + "A".repeat(secret.length()));
    tampered.put("the real secret under another shop", otherShop + "." + secret);
    tampered.put("the real secret, one character changed", flipLast(real));

    for (Map.Entry<String, String> cookie : tampered.entrySet()) {
      HttpResponse<String> response = refresh(cookie.getValue());
      assertThat(response.statusCode()).as(cookie.getKey()).isEqualTo(401);
      assertThat(JSON.readTree(response.body()).get("code").asString())
          .as(cookie.getKey())
          .isEqualTo("AUTH-001");
    }
    // None of that counted as reusing the real token: it still refreshes.
    assertThat(refresh(real).statusCode()).isEqualTo(200);
  }

  static String flipLast(String token) {
    char last = token.charAt(token.length() - 1);
    return token.substring(0, token.length() - 1) + (last == 'A' ? 'B' : 'A');
  }

  static String cookieValue(HttpResponse<String> response) {
    String header =
        response.headers().allValues("Set-Cookie").stream()
            .filter(cookie -> cookie.startsWith(RefreshCookie.NAME + "="))
            .findFirst()
            .orElseThrow();
    return header.substring(RefreshCookie.NAME.length() + 1, header.indexOf(';'));
  }

  // ---- Helpers --------------------------------------------------------------------------------

  HttpResponse<String> signIn(Map<String, String> extra) throws Exception {
    Map<String, String> body = new LinkedHashMap<>();
    body.put("email", email);
    body.put("password", PASSWORD);
    body.putAll(extra);
    return send(
        request("/api/v1/auth/login")
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body))));
  }

  HttpResponse<String> refresh(String cookie) throws Exception {
    return send(
        request("/api/v1/auth/refresh")
            .header("Cookie", RefreshCookie.NAME + "=" + cookie)
            .header("Origin", ADMIN)
            .POST(HttpRequest.BodyPublishers.noBody()));
  }

  HttpResponse<String> get(String path, String token) throws Exception {
    HttpRequest.Builder request = request(path).GET();
    if (token != null) {
      request.header("Authorization", "Bearer " + token);
    }
    return send(request);
  }

  /** Each request from its own address, so the per-address sign-in limit doesn't interfere. */
  HttpRequest.Builder request(String path) {
    int n = ADDRESSES.incrementAndGet();
    return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
        .header("Accept", "application/json")
        .header("X-Forwarded-For", "203.0." + (n / 250) + "." + (n % 250 + 1));
  }

  static HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
  }
}
