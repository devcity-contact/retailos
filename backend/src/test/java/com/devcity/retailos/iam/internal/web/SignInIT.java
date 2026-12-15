package com.devcity.retailos.iam.internal.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devcity.retailos.WebIntegrationTest;
import com.devcity.retailos.iam.internal.service.PasswordHasher;
import com.devcity.retailos.testdata.TestShop;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * AUTN-07, over HTTP with the application logged in as {@code retailos_app}: {@code POST
 * /api/v1/auth/login} signs a person in with e-mail and password, answers a wrong e-mail and a
 * wrong password the same way, refuses a suspended shop, an account with two-step sign-in and a
 * turned-off account, locks an account after failed sign-ins, and hashes an old-settings password
 * again.
 *
 * <p>Each request comes from its own address (X-Forwarded-For, which Tomcat takes from localhost),
 * so the per-address sign-in limit (AUTN-06) doesn't stop the test.
 */
class SignInIT extends WebIntegrationTest {

  static final JsonMapper JSON = JsonMapper.builder().build();
  static final String PASSWORD = "Kandy lake at dawn 2026";
  static final AtomicInteger ADDRESSES = new AtomicInteger();

  @Autowired PasswordHasher passwords;
  @Autowired JwtDecoder tokens;

  TestShop shop;
  UUID nimal;
  UUID manager;
  String email;

  @BeforeEach
  void aShopWithAManager() {
    shop = TestShop.create(owner, "Sign-in shop " + UUID.randomUUID(), "CMB01");
    shop.branch("KDY01");
    manager = shop.role("Manager", "sale.discount.override");
    nimal = shop.user("Nimal Perera");
    shop.grant(nimal, manager, shop.branch());
    email = "nimal." + UUID.randomUUID() + "@sign-in.test";
    owner
        .sql("update app_user set email = :email, password_hash = :hash where id = :id")
        .param("email", email)
        .param("hash", passwords.hash(PASSWORD))
        .param("id", nimal)
        .update();
  }

  @Test
  void theRightPasswordGivesAnAccessTokenForThePersonAndTheirBranches() throws Exception {
    HttpResponse<String> response = signIn(email.toUpperCase(), PASSWORD);

    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    assertThat(response.headers().firstValue("Cache-Control"))
        .hasValueSatisfying(value -> assertThat(value).contains("no-store"));
    JsonNode body = JSON.readTree(response.body());
    assertThat(body.get("tokenType").asString()).isEqualTo("Bearer");
    assertThat(body.get("user").get("id").asString()).isEqualTo(nimal.toString());
    assertThat(body.get("user").get("fullName").asString()).isEqualTo("Nimal Perera");
    assertThat(body.get("tenantId").asString()).isEqualTo(shop.tenant().toString());
    assertThat(body.get("branches")).hasSize(1);
    assertThat(body.get("branches").get(0).get("code").asString()).isEqualTo("CMB01");

    Jwt token = tokens.decode(body.get("accessToken").asString());
    assertThat(token.getSubject()).isEqualTo(nimal.toString());
    assertThat(token.getClaimAsString("tid")).isEqualTo(shop.tenant().toString());
    assertThat(token.getClaimAsStringList("roles")).isEqualTo(List.of(manager.toString()));
    assertThat(token.getClaimAsString("bid")).isNull();
  }

  @Test
  void aWrongPasswordAndAnUnknownEmailGetTheSameAnswer() throws Exception {
    HttpResponse<String> wrongPassword = signIn(email, "Not the password at all");
    HttpResponse<String> unknownEmail = signIn("nobody." + UUID.randomUUID() + "@x.test", PASSWORD);

    for (HttpResponse<String> response : List.of(wrongPassword, unknownEmail)) {
      assertThat(response.statusCode()).isEqualTo(401);
      JsonNode problem = JSON.readTree(response.body());
      assertThat(problem.get("code").asString()).isEqualTo("AUTH-002");
      assertThat(problem.get("title").asString()).isEqualTo("Wrong e-mail or password");
    }
    assertThat(JSON.readTree(wrongPassword.body()).get("detail"))
        .isEqualTo(JSON.readTree(unknownEmail.body()).get("detail"));
  }

  @Test
  void aSuspendedShopGetsTen001() throws Exception {
    owner
        .sql("update tenant set status = 'SUSPENDED' where id = :id")
        .param("id", shop.tenant())
        .update();

    HttpResponse<String> response = signIn(email, PASSWORD);

    assertThat(response.statusCode()).isEqualTo(403);
    assertThat(JSON.readTree(response.body()).get("code").asString()).isEqualTo("TEN-001");
  }

  @Test
  void anAccountWithTwoStepSignInNeedsItsCode() throws Exception {
    owner.sql("update app_user set mfa_enabled = true where id = :id").param("id", nimal).update();

    HttpResponse<String> response = signIn(email, PASSWORD);

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(JSON.readTree(response.body()).get("code").asString()).isEqualTo("AUTH-004");
  }

  @Test
  void aTurnedOffAccountCantSignIn() throws Exception {
    owner.sql("update app_user set active = false where id = :id").param("id", nimal).update();

    HttpResponse<String> response = signIn(email, PASSWORD);

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(JSON.readTree(response.body()).get("code").asString()).isEqualTo("AUTH-002");
  }

  @Test
  void elevenFailuresLockTheAccountWhateverAddressTheyComeFrom() throws Exception {
    for (int i = 1; i <= 11; i++) {
      assertThat(signIn(email, "Wrong password " + i).statusCode())
          .as("failure %d", i)
          .isEqualTo(401);
    }

    HttpResponse<String> locked = signIn(email, PASSWORD);

    assertThat(locked.statusCode()).isEqualTo(429);
    assertThat(locked.headers().firstValue("Retry-After")).isPresent();
    assertThat(JSON.readTree(locked.body()).get("code").asString()).isEqualTo("REQ-008");
  }

  @Test
  void aPasswordHashedWithOlderSettingsIsHashedAgain() throws Exception {
    String old = new PasswordHasher(19_456, 2, 1, 4).hash(PASSWORD);
    owner
        .sql("update app_user set password_hash = :hash where id = :id")
        .param("hash", old)
        .param("id", nimal)
        .update();

    assertThat(signIn(email, PASSWORD).statusCode()).isEqualTo(200);

    String stored =
        owner
            .sql("select password_hash from app_user where id = :id")
            .param("id", nimal)
            .query(String.class)
            .single();
    assertThat(stored).isNotEqualTo(old).contains("m=65536,t=3,p=1");
  }

  @Test
  void anEmailBelongsToOneAccountAcrossEveryShop() {
    TestShop other = TestShop.create(owner, "Another shop " + UUID.randomUUID(), "GAL01");
    UUID someone = other.user("Someone else");

    assertThatThrownBy(() ->
            owner
                .sql("update app_user set email = :email where id = :id")
                .param("email", email.toUpperCase())
                .param("id", someone)
                .update())
        .isInstanceOf(DuplicateKeyException.class);
  }

  @Test
  void aRequestWithoutAPasswordIsInvalid() throws Exception {
    HttpResponse<String> response = post("{\"email\": \"" + email + "\"}");

    assertThat(response.statusCode()).isEqualTo(400);
    assertThat(JSON.readTree(response.body()).get("code").asString()).isEqualTo("VAL-001");
  }

  HttpResponse<String> signIn(String email, String password) throws Exception {
    return post(JSON.writeValueAsString(java.util.Map.of("email", email, "password", password)));
  }

  HttpResponse<String> post(String body) throws Exception {
    int n = ADDRESSES.incrementAndGet();
    HttpRequest request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/auth/login"))
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .header("X-Forwarded-For", "203.0." + (n / 250) + "." + (n % 250 + 1))
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build();
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
  }
}
