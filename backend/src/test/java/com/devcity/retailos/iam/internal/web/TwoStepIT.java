package com.devcity.retailos.iam.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.WebIntegrationTest;
import com.devcity.retailos.iam.internal.service.PasswordHasher;
import com.devcity.retailos.testdata.TestShop;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * AUTN-08, over HTTP with the application logged in as {@code retailos_app}: setting up two-step
 * sign-in with an authenticator app, signing in with its codes or a recovery code, each working
 * once, and the setup-only token an owner gets until it is set up. The codes are made here with the
 * JDK, apart from the application's own TOTP code.
 */
class TwoStepIT extends WebIntegrationTest {

  static final JsonMapper JSON = JsonMapper.builder().build();
  static final String PASSWORD = "Galle fort at sunset 99";
  static final AtomicInteger ADDRESSES = new AtomicInteger();

  @Autowired PasswordHasher passwords;

  TestShop shop;

  @BeforeEach
  void aShop() {
    shop = TestShop.create(owner, "Two-step shop " + UUID.randomUUID(), "CMB01");
  }

  /** A person with a password and the given permissions, in every branch; their e-mail. */
  String person(String name, String... permissions) {
    UUID user = shop.user(name);
    shop.grant(user, shop.role("Role " + UUID.randomUUID(), permissions), null);
    String email = "p." + UUID.randomUUID() + "@two-step.test";
    owner
        .sql("update app_user set email = :email, password_hash = :hash where id = :id")
        .param("email", email)
        .param("hash", passwords.hash(PASSWORD))
        .param("id", user)
        .update();
    return email;
  }

  @Test
  void setUpThenSignInWithACodeOrARecoveryCodeEachOnce() throws Exception {
    String email = person("Kumari Silva", "sale.create");
    JsonNode first = json(signIn(email, Map.of()), 200);
    assertThat(first.get("twoStepSetupRequired").asBoolean()).isFalse();
    String token = first.get("accessToken").asString();

    JsonNode setup = json(post("/api/v1/auth/mfa/setup", token, null), 200);
    String uri = setup.get("otpauthUri").asString();
    assertThat(uri).startsWith("otpauth://totp/RetailOS%3A").contains("issuer=RetailOS");
    byte[] secret = base32(setup.get("secret").asString());
    long now = step();

    assertThat(
            code(
                post(
                    "/api/v1/auth/mfa/confirm",
                    token,
                    "{\"code\": \"" + other(secret, now) + "\"}")))
        .isEqualTo("AUTH-005");
    JsonNode on =
        json(
            post("/api/v1/auth/mfa/confirm", token, "{\"code\": \"" + totp(secret, now) + "\"}"),
            200);
    assertThat(on.get("recoveryCodes")).hasSize(10);
    String recovery = on.get("recoveryCodes").get(0).asString();
    assertThat(code(post("/api/v1/auth/mfa/setup", token, null))).isEqualTo("AUTH-006");

    assertThat(code(signIn(email, Map.of()))).isEqualTo("AUTH-004");
    String next = totp(secret, now + 1);
    assertThat(json(signIn(email, Map.of("totpCode", next)), 200).get("accessToken")).isNotNull();
    assertThat(code(signIn(email, Map.of("totpCode", next))))
        .as("the same code twice")
        .isEqualTo("AUTH-004");

    assertThat(
            json(signIn(email, Map.of("recoveryCode", recovery.toUpperCase())), 200)
                .get("accessToken"))
        .isNotNull();
    assertThat(code(signIn(email, Map.of("recoveryCode", recovery))))
        .as("a recovery code twice")
        .isEqualTo("AUTH-004");
  }

  @Test
  void theSecretIsStoredEncrypted() throws Exception {
    String email = person("Nimal Perera", "sale.create");
    String token = json(signIn(email, Map.of()), 200).get("accessToken").asString();
    byte[] secret =
        base32(json(post("/api/v1/auth/mfa/setup", token, null), 200).get("secret").asString());

    byte[] stored =
        owner
            .sql("select mfa_secret from app_user where lower(email) = lower(:email)")
            .param("email", email)
            .query(byte[].class)
            .single();

    assertThat(stored).hasSize(1 + 12 + secret.length + 16);
    assertThat(stored[0]).isEqualTo((byte) 1);
  }

  @Test
  void anOwnerWithoutTwoStepGetsATokenForSettingItUpOnly() throws Exception {
    String email = person("Sunil Fernando", "tenant.settings", "sale.create");

    JsonNode signedIn = json(signIn(email, Map.of()), 200);
    assertThat(signedIn.get("twoStepSetupRequired").asBoolean()).isTrue();
    String token = signedIn.get("accessToken").asString();

    HttpResponse<String> elsewhere = get("/api/v1/.well-known/jwks.json", token);
    assertThat(elsewhere.statusCode()).isEqualTo(403);
    assertThat(code(elsewhere)).isEqualTo("AUTH-007");
    assertThat(json(post("/api/v1/auth/mfa/setup", token, null), 200).get("otpauthUri"))
        .isNotNull();
  }

  // ---- HTTP -----------------------------------------------------------------------------------

  HttpResponse<String> signIn(String email, Map<String, String> extra) throws Exception {
    Map<String, String> body = new LinkedHashMap<>();
    body.put("email", email);
    body.put("password", PASSWORD);
    body.putAll(extra);
    return post("/api/v1/auth/login", null, JSON.writeValueAsString(body));
  }

  HttpResponse<String> post(String path, String token, String body) throws Exception {
    HttpRequest.Builder request =
        builder(path, token)
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body == null ? "" : body));
    return send(request);
  }

  HttpResponse<String> get(String path, String token) throws Exception {
    return send(builder(path, token).GET());
  }

  HttpRequest.Builder builder(String path, String token) {
    int n = ADDRESSES.incrementAndGet();
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Accept", "application/json")
            .header("X-Forwarded-For", "198.51." + (n / 250) + "." + (n % 250 + 1));
    if (token != null) {
      request.header("Authorization", "Bearer " + token);
    }
    return request;
  }

  static HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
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

  // ---- Codes, RFC 6238 with the JDK -----------------------------------------------------------

  static long step() {
    return Instant.now().getEpochSecond() / 30;
  }

  static String totp(byte[] secret, long step) throws Exception {
    Mac mac = Mac.getInstance("HmacSHA1");
    mac.init(new SecretKeySpec(secret, "HmacSHA1"));
    byte[] hash = mac.doFinal(ByteBuffer.allocate(8).putLong(step).array());
    int offset = hash[hash.length - 1] & 0x0f;
    int binary =
        ((hash[offset] & 0x7f) << 24)
            | ((hash[offset + 1] & 0xff) << 16)
            | ((hash[offset + 2] & 0xff) << 8)
            | (hash[offset + 3] & 0xff);
    return String.format("%06d", binary % 1_000_000);
  }

  /** A six-digit code that is right for none of the steps around now. */
  static String other(byte[] secret, long now) throws Exception {
    for (int candidate = 0; ; candidate++) {
      String code = String.format("%06d", candidate);
      if (!code.equals(totp(secret, now - 1))
          && !code.equals(totp(secret, now))
          && !code.equals(totp(secret, now + 1))
          && !code.equals(totp(secret, now + 2))) {
        return code;
      }
    }
  }

  static byte[] base32(String text) {
    String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    int buffer = 0;
    int bits = 0;
    for (char c : text.toCharArray()) {
      buffer = (buffer << 5) | alphabet.indexOf(c);
      bits += 5;
      if (bits >= 8) {
        out.write((buffer >> (bits - 8)) & 0xff);
        bits -= 8;
      }
    }
    return out.toByteArray();
  }
}
