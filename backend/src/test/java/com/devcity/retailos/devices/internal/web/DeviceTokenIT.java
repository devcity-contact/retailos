package com.devcity.retailos.devices.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.WebIntegrationTest;
import com.devcity.retailos.iam.internal.service.AccessTokens;
import com.devcity.retailos.testdata.TestShop;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.ECPrivateKey;
import java.security.spec.ECGenParameterSpec;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * DEVC-04 over HTTP, with the application logged in as {@code retailos_app}: a register's own token
 * for an assertion signed with its key, where that token is accepted, and the X-Device-Id and
 * device status checks on every request.
 */
class DeviceTokenIT extends WebIntegrationTest {

  static final JsonMapper JSON = JsonMapper.builder().build();
  static final AtomicInteger ADDRESSES = new AtomicInteger();

  @Autowired AccessTokens tokens;

  TestShop shop;
  KeyPair keys;
  UUID device;
  UUID cashier;

  @BeforeEach
  void anEnrolledRegister() throws Exception {
    shop = TestShop.create(WebIntegrationTest.owner, "Device shop " + UUID.randomUUID(), "CMB01");
    KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
    generator.initialize(new ECGenParameterSpec("secp256r1"));
    keys = generator.generateKeyPair();
    device =
        WebIntegrationTest.owner
            .sql(
                "insert into device (tenant_id, register_id, platform, public_key)"
                    + " values (:t, :r, 'ANDROID', :k) returning id")
            .param("t", shop.tenant())
            .param("r", shop.register())
            .param("k", Base64.getEncoder().encodeToString(keys.getPublic().getEncoded()))
            .query(UUID.class)
            .single();
    cashier = shop.user("Sachini");
    shop.grant(cashier, shop.role("Till", "sale.create"), null);
  }

  String assertion(KeyPair with, UUID tenant) throws Exception {
    SignedJWT jwt =
        new SignedJWT(
            new JWSHeader(JWSAlgorithm.ES256),
            new JWTClaimsSet.Builder()
                .issuer(device.toString())
                .audience("retailos")
                .claim("tid", tenant.toString())
                .issueTime(new Date())
                .expirationTime(Date.from(Instant.now().plusSeconds(60)))
                .jwtID(UUID.randomUUID().toString())
                .build());
    jwt.sign(new ECDSASigner((ECPrivateKey) with.getPrivate()));
    return jwt.serialize();
  }

  @Test
  void aRegisterGetsItsOwnTokenForItsSignature() throws Exception {
    HttpResponse<String> response = token(device, assertion(keys, shop.tenant()));

    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    assertThat(response.headers().firstValue("Cache-Control"))
        .hasValueSatisfying(value -> assertThat(value).contains("no-store"));
    JsonNode claims = claims(JSON.readTree(response.body()).get("accessToken").asString());
    assertThat(claims.get("did").asString()).isEqualTo(device.toString());
    assertThat(claims.get("bid").asString()).isEqualTo(shop.branch().toString());
    assertThat(claims.get("tid").asString()).isEqualTo(shop.tenant().toString());
    assertThat(claims.get("scp").asString()).isEqualTo("device");
    assertThat(claims.has("sub")).as("no person").isFalse();
    assertThat(
            WebIntegrationTest.owner
                .sql("select last_seen_at is not null from device where id = :d")
                .param("d", device)
                .query(Boolean.class)
                .single())
        .isTrue();
  }

  @Test
  void aDevicesOwnTokenNeedsAPersonForEverythingElse() throws Exception {
    String token =
        JSON.readTree(token(device, assertion(keys, shop.tenant())).body())
            .get("accessToken")
            .asString();

    HttpResponse<String> refused = get("/api/v1/permissions", token, device);
    assertThat(refused.statusCode()).isEqualTo(403);
    assertThat(JSON.readTree(refused.body()).get("code").asString()).isEqualTo("AUTH-013");
    assertThat(get("/api/v1/permissions", token, null).statusCode())
        .as("without its X-Device-Id")
        .isEqualTo(401);
  }

  @Test
  void aTokenBoundToADeviceComesWithItsXDeviceIdAndOnlyThen() throws Exception {
    String bound = personToken(device);
    String unbound = personToken(null);

    assertThat(get("/api/v1/permissions", bound, device).statusCode()).isEqualTo(200);
    assertThat(get("/api/v1/permissions", bound, null).statusCode()).isEqualTo(401);
    assertThat(get("/api/v1/permissions", bound, UUID.randomUUID()).statusCode()).isEqualTo(401);
    assertThat(get("/api/v1/permissions", unbound, device).statusCode())
        .as("a device id the token doesn't vouch for")
        .isEqualTo(401);
    assertThat(get("/api/v1/permissions", unbound, null).statusCode()).isEqualTo(200);
  }

  @Test
  void aLockedRetiredOrDeactivatedRegistersDeviceIsRefused() throws Exception {
    String bound = personToken(device);
    setStatus("LOCKED");

    assertThat(problem(token(device, assertion(keys, shop.tenant())), 403)).isEqualTo("DEV-002");
    assertThat(problem(get("/api/v1/permissions", bound, device), 403)).isEqualTo("DEV-002");

    setStatus("RETIRED");
    assertThat(problem(token(device, assertion(keys, shop.tenant())), 403)).isEqualTo("DEV-002");

    setStatus("ACTIVE");
    WebIntegrationTest.owner
        .sql("update register set archived_at = now() where id = :r")
        .param("r", shop.register())
        .update();
    assertThat(problem(token(device, assertion(keys, shop.tenant())), 403)).isEqualTo("DEV-002");
  }

  @Test
  void aBadReusedOrForeignAssertionGetsNoToken() throws Exception {
    KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
    generator.initialize(new ECGenParameterSpec("secp256r1"));
    String once = assertion(keys, shop.tenant());

    assertThat(problem(token(device, assertion(generator.generateKeyPair(), shop.tenant())), 401))
        .isEqualTo("AUTH-001");
    assertThat(token(device, once).statusCode()).isEqualTo(200);
    assertThat(problem(token(device, once), 401)).as("used again").isEqualTo("AUTH-001");
    assertThat(problem(token(UUID.randomUUID(), assertion(keys, shop.tenant())), 401))
        .isEqualTo("AUTH-001");
    assertThat(problem(token(device, assertion(keys, UUID.randomUUID())), 401))
        .as("another shop")
        .isEqualTo("AUTH-001");
    assertThat(problem(token(device, "hello"), 401)).isEqualTo("AUTH-001");
  }

  // ---- Helpers --------------------------------------------------------------------------------

  void setStatus(String status) {
    WebIntegrationTest.owner
        .sql("update device set status = :s where id = :d")
        .param("s", status)
        .param("d", device)
        .update();
  }

  String personToken(UUID boundTo) {
    int version =
        WebIntegrationTest.owner
            .sql("select token_version from app_user where id = :id")
            .param("id", cashier)
            .query(Integer.class)
            .single();
    return tokens
        .issue(
            new AccessTokens.Subject(
                cashier, shop.tenant(), shop.branch(), boundTo, List.of(), version, false))
        .value();
  }

  static JsonNode claims(String jwt) {
    return JSON.readTree(
        new String(Base64.getUrlDecoder().decode(jwt.split("\\.")[1]), StandardCharsets.UTF_8));
  }

  static String problem(HttpResponse<String> response, int status) {
    assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
    return JSON.readTree(response.body()).get("code").asString();
  }

  HttpResponse<String> token(UUID deviceId, String assertion) throws Exception {
    int n = ADDRESSES.incrementAndGet();
    HttpRequest request =
        HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/api/v1/devices/" + deviceId + "/token"))
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .header("X-Forwarded-For", "198.18." + (n / 250) + "." + (n % 250 + 1))
            .POST(
                HttpRequest.BodyPublishers.ofString(
                    JSON.writeValueAsString(java.util.Map.of("assertion", assertion))))
            .build();
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
  }

  HttpResponse<String> get(String path, String token, UUID deviceId) throws Exception {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Accept", "application/json")
            .header("Authorization", "Bearer " + token);
    if (deviceId != null) {
      request.header("X-Device-Id", deviceId.toString());
    }
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request.GET().build(), HttpResponse.BodyHandlers.ofString());
    }
  }
}
