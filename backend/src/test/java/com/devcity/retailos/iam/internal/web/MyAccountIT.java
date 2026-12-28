package com.devcity.retailos.iam.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.WebIntegrationTest;
import com.devcity.retailos.iam.internal.service.AccessTokens;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * ADMA-11, over HTTP with real sign-ins: a person changes their own password (the current one
 * checked, the new one by the policy, every other sign-in ended, this one kept), lists the sign-ins
 * they have open with this one marked, ends one, and keeps a language that {@code GET /api/v1/me}
 * gives back. Always themselves: another person's sign-in can't be ended, and a register's own
 * token gets nothing.
 */
class MyAccountIT extends WebIntegrationTest {

  static final JsonMapper JSON = JsonMapper.builder().build();
  static final String PASSWORD = "Sigiriya rock at noon 7";
  static final String NEW_PASSWORD = "Adam's Peak before dawn 9";
  static final String ADMIN = "http://localhost:5173";
  static final String EDGE = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Edg/131.0";
  static final String CHROME_ANDROID = "Mozilla/5.0 (Linux; Android 14) Chrome/131.0 Mobile";
  static final AtomicInteger ADDRESSES = new AtomicInteger(1000);

  @Autowired PasswordHasher passwords;
  @Autowired AccessTokens tokens;

  TestShop shop;

  @BeforeEach
  void aShop() {
    shop = TestShop.create(owner, "My account shop " + UUID.randomUUID(), "CMB01");
  }

  /** A person who signs in with e-mail and password, as a cashier; their id and e-mail. */
  Map.Entry<UUID, String> person() {
    UUID user = shop.user("Nimal Perera");
    shop.grant(user, shop.role("Role " + UUID.randomUUID(), "sale.create"), null);
    String email = "n." + UUID.randomUUID() + "@account.test";
    owner
        .sql("update app_user set email = :email, password_hash = :hash where id = :id")
        .param("email", email)
        .param("hash", passwords.hash(PASSWORD))
        .param("id", user)
        .update();
    return Map.entry(user, email);
  }

  /** A sign-in from a browser: its access token and refresh token. */
  record SignIn(String access, String refresh) {}

  SignIn signIn(String email, String password, String browser) throws Exception {
    HttpResponse<String> response =
        send(
            request("/api/v1/auth/login")
                .header("Content-Type", "application/json")
                .header("User-Agent", browser)
                .POST(
                    HttpRequest.BodyPublishers.ofString(
                        JSON.writeValueAsString(Map.of("email", email, "password", password)))));
    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    return new SignIn(
        JSON.readTree(response.body()).get("accessToken").asString(),
        cookie(response).orElseThrow());
  }

  HttpResponse<String> refresh(String refreshToken) throws Exception {
    return send(
        request("/api/v1/auth/refresh")
            .header("Origin", ADMIN)
            .header("Cookie", RefreshCookie.NAME + "=" + refreshToken)
            .POST(HttpRequest.BodyPublishers.noBody()));
  }

  HttpResponse<String> call(String method, String path, String access, Object body)
      throws Exception {
    HttpRequest.Builder request = request(path).header("Authorization", "Bearer " + access);
    if (body != null) {
      request
          .header("Content-Type", "application/json")
          .method(method, HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
    } else {
      request.method(method, HttpRequest.BodyPublishers.noBody());
    }
    return send(request);
  }

  HttpResponse<String> changePassword(String access, String current, String next) throws Exception {
    return call(
        "PUT",
        "/api/v1/me/password",
        access,
        Map.of("currentPassword", current, "newPassword", next));
  }

  @Test
  void changingThePasswordEndsEveryOtherSignInAndKeepsThisOne() throws Exception {
    Map.Entry<UUID, String> nimal = person();
    SignIn here = signIn(nimal.getValue(), PASSWORD, EDGE);
    SignIn elsewhere = signIn(nimal.getValue(), PASSWORD, CHROME_ANDROID);

    HttpResponse<String> changed = changePassword(here.access(), PASSWORD, NEW_PASSWORD);

    assertThat(changed.statusCode()).as(changed.body()).isEqualTo(204);
    assertThat(refresh(elsewhere.refresh()).statusCode()).as("the other sign-in").isEqualTo(401);
    assertThat(call("GET", "/api/v1/me", here.access(), null).statusCode())
        .as("this sign-in's old token: the token version went up")
        .isEqualTo(401);
    HttpResponse<String> refreshed = refresh(here.refresh());
    assertThat(refreshed.statusCode()).as("this sign-in goes on").isEqualTo(200);
    String access = JSON.readTree(refreshed.body()).get("accessToken").asString();
    assertThat(call("GET", "/api/v1/me", access, null).statusCode()).isEqualTo(200);
    assertThat(signIn(nimal.getValue(), NEW_PASSWORD, EDGE).access()).isNotBlank();
    assertThat(
            send(request("/api/v1/auth/login")
                    .header("Content-Type", "application/json")
                    .POST(
                        HttpRequest.BodyPublishers.ofString(
                            JSON.writeValueAsString(
                                Map.of("email", nimal.getValue(), "password", PASSWORD)))))
                .statusCode())
        .as("the old password")
        .isEqualTo(401);
    assertThat(
            owner
                .sql(
                    "select count(*) from audit_log where entity_id = :id"
                        + " and action = 'password.changed'")
                .param("id", nimal.getKey())
                .query(Long.class)
                .single())
        .isEqualTo(1);
  }

  @Test
  void aWrongCurrentPasswordOrAWeakNewOneChangesNothing() throws Exception {
    Map.Entry<UUID, String> nimal = person();
    SignIn here = signIn(nimal.getValue(), PASSWORD, EDGE);

    HttpResponse<String> wrong = changePassword(here.access(), "not my password", NEW_PASSWORD);
    HttpResponse<String> weak = changePassword(here.access(), PASSWORD, "short");

    assertThat(wrong.statusCode()).isEqualTo(400);
    assertThat(code(wrong)).isEqualTo("AUTH-016");
    assertThat(weak.statusCode()).isEqualTo(400);
    assertThat(code(weak)).isEqualTo("VAL-001");
    assertThat(weak.body()).contains("newPassword");
    assertThat(signIn(nimal.getValue(), PASSWORD, EDGE).access())
        .as("the password is as it was")
        .isNotBlank();
  }

  @Test
  void thePersonSeesTheirSignInsWithThisOneMarkedAndEndsAnother() throws Exception {
    Map.Entry<UUID, String> nimal = person();
    SignIn here = signIn(nimal.getValue(), PASSWORD, EDGE);
    SignIn phone = signIn(nimal.getValue(), PASSWORD, CHROME_ANDROID);

    JsonNode sessions = json(call("GET", "/api/v1/me/sessions", here.access(), null), 200);

    assertThat(sessions).hasSize(2);
    JsonNode current = null;
    JsonNode other = null;
    for (JsonNode session : sessions) {
      if (session.get("current").asBoolean()) {
        current = session;
      } else {
        other = session;
      }
    }
    assertThat(current).isNotNull();
    assertThat(current.get("userAgent").asString()).isEqualTo(EDGE);
    assertThat(other).isNotNull();
    assertThat(other.get("userAgent").asString()).isEqualTo(CHROME_ANDROID);
    assertThat(other.get("startedAt").asString()).isNotBlank();
    assertThat(other.get("lastUsedAt").asString()).isNotBlank();

    String otherId = other.get("id").asString();
    assertThat(call("DELETE", "/api/v1/me/sessions/" + otherId, here.access(), null).statusCode())
        .isEqualTo(204);
    assertThat(refresh(phone.refresh()).statusCode()).as("the phone is signed out").isEqualTo(401);
    assertThat(json(call("GET", "/api/v1/me/sessions", here.access(), null), 200)).hasSize(1);
    assertThat(call("DELETE", "/api/v1/me/sessions/" + otherId, here.access(), null).statusCode())
        .as("already ended")
        .isEqualTo(404);
  }

  @Test
  void someoneElsesSignInCantBeSeenOrEnded() throws Exception {
    Map.Entry<UUID, String> nimal = person();
    Map.Entry<UUID, String> kumari = person();
    SignIn nimalHere = signIn(nimal.getValue(), PASSWORD, EDGE);
    SignIn kumariHere = signIn(kumari.getValue(), PASSWORD, EDGE);
    String kumarisSession =
        json(call("GET", "/api/v1/me/sessions", kumariHere.access(), null), 200)
            .get(0)
            .get("id")
            .asString();

    assertThat(json(call("GET", "/api/v1/me/sessions", nimalHere.access(), null), 200)).hasSize(1);
    assertThat(
            call("DELETE", "/api/v1/me/sessions/" + kumarisSession, nimalHere.access(), null)
                .statusCode())
        .isEqualTo(404);
    assertThat(refresh(kumariHere.refresh()).statusCode()).as("Kumari is still in").isEqualTo(200);
  }

  @Test
  void aChosenLanguageComesBackWithTheTwoStepState() throws Exception {
    Map.Entry<UUID, String> nimal = person();
    SignIn here = signIn(nimal.getValue(), PASSWORD, EDGE);
    JsonNode before = json(call("GET", "/api/v1/me", here.access(), null), 200);

    HttpResponse<String> chosen =
        call("PUT", "/api/v1/me/language", here.access(), Map.of("language", "si"));
    HttpResponse<String> unknown =
        call("PUT", "/api/v1/me/language", here.access(), Map.of("language", "fr"));

    assertThat(before.get("language") == null || before.get("language").isNull())
        .as("none until chosen")
        .isTrue();
    assertThat(before.get("twoStepEnabled").asBoolean()).isFalse();
    assertThat(before.get("twoStepRequired").asBoolean()).isFalse();
    assertThat(chosen.statusCode()).isEqualTo(204);
    assertThat(unknown.statusCode()).isEqualTo(400);
    assertThat(json(call("GET", "/api/v1/me", here.access(), null), 200).get("language").asString())
        .isEqualTo("si");
  }

  @Test
  void aRegistersOwnTokenHasNoAccount() throws Exception {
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

    for (HttpRequest.Builder request :
        new HttpRequest.Builder[] {
          request("/api/v1/me/sessions").GET(),
          request("/api/v1/me/language")
              .header("Content-Type", "application/json")
              .PUT(HttpRequest.BodyPublishers.ofString("{\"language\":\"ta\"}")),
          request("/api/v1/me/password")
              .header("Content-Type", "application/json")
              .PUT(
                  HttpRequest.BodyPublishers.ofString(
                      JSON.writeValueAsString(
                          Map.of("currentPassword", PASSWORD, "newPassword", NEW_PASSWORD))))
        }) {
      HttpResponse<String> response =
          send(
              request
                  .header("Authorization", "Bearer " + register)
                  .header("X-Device-Id", device.toString()));

      assertThat(response.statusCode()).as(response.body()).isEqualTo(403);
      assertThat(code(response)).isEqualTo("AUTH-013");
    }
  }

  HttpRequest.Builder request(String path) {
    int n = ADDRESSES.incrementAndGet();
    return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
        .header("Accept", "application/json")
        .header("X-Forwarded-For", "198.19." + (n / 250) + "." + (n % 250 + 1));
  }

  static HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
  }

  static Optional<String> cookie(HttpResponse<String> response) {
    return response.headers().allValues("Set-Cookie").stream()
        .filter(c -> c.startsWith(RefreshCookie.NAME + "=") && !c.contains("Max-Age=0"))
        .findFirst()
        .map(c -> c.split(";", 2)[0])
        .map(pair -> pair.substring(pair.indexOf('=') + 1));
  }

  static JsonNode json(HttpResponse<String> response, int status) {
    assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
    return JSON.readTree(response.body());
  }

  static String code(HttpResponse<String> response) {
    return JSON.readTree(response.body()).get("code").asString();
  }
}
