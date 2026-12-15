package com.devcity.retailos.iam.internal.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.devcity.retailos.WebIntegrationTest;
import com.devcity.retailos.iam.internal.service.PasswordHasher;
import com.devcity.retailos.platform.mail.Mail;
import com.devcity.retailos.platform.mail.MailSender;
import com.devcity.retailos.testdata.TestShop;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * AUTN-14, over HTTP with the application logged in as {@code retailos_app}: asking for a reset
 * always answers 202 and e-mails a one-time link only to an account; the link sets a new password
 * that passes the policy, works once, expires, and signs the person out everywhere. E-mails are
 * caught here instead of sent; token versions aren't kept (cache-for 0s), so sign-out shows at
 * once.
 */
@TestPropertySource(properties = "retailos.security.token-versions.cache-for=0s")
class PasswordResetIT extends WebIntegrationTest {

  /** Every e-mail the application sends, instead of sending it. */
  @TestConfiguration
  static class Outbox {

    static final List<Mail> SENT = new CopyOnWriteArrayList<>();

    @Bean
    @Primary
    MailSender caught() {
      return SENT::add;
    }
  }

  static final JsonMapper JSON = JsonMapper.builder().build();
  static final String OLD = "Old harbour password 1";
  static final String NEW = "New lighthouse password 2";
  static final String ADMIN = "http://localhost:5173";
  static final AtomicInteger ADDRESSES = new AtomicInteger();

  @Autowired PasswordHasher passwords;

  TestShop shop;
  UUID nimal;
  String email;

  @BeforeEach
  void aPerson() {
    shop = TestShop.create(owner, "Reset shop " + UUID.randomUUID(), "CMB01");
    nimal = shop.user("Nimal Perera");
    shop.grant(nimal, shop.role("Manager", "sale.create"), null);
    email = "n." + UUID.randomUUID() + "@reset.test";
    owner
        .sql("update app_user set email = :email, password_hash = :hash where id = :id")
        .param("email", email)
        .param("hash", passwords.hash(OLD))
        .param("id", nimal)
        .update();
  }

  /** Asks for a reset and returns the e-mail that went out for it. */
  Mail askAndCatch(String language) throws Exception {
    int before = sentTo(email).size();
    assertThat(post("/api/v1/auth/password-reset", Map.of("email", email), language).statusCode())
        .isEqualTo(202);
    await().atMost(Duration.ofSeconds(10)).until(() -> sentTo(email).size() > before);
    return sentTo(email).getLast();
  }

  static List<Mail> sentTo(String address) {
    return Outbox.SENT.stream().filter(mail -> mail.to().equals(address)).toList();
  }

  static String tokenOf(Mail mail) {
    String link = String.valueOf(mail.args()[1]);
    assertThat(link).startsWith(ADMIN + "/reset-password#token=");
    return link.substring(link.indexOf("#token=") + "#token=".length());
  }

  @Test
  void anEmailWithoutAnAccountGets202AndNoMail() throws Exception {
    String nobody = "nobody." + UUID.randomUUID() + "@reset.test";

    assertThat(post("/api/v1/auth/password-reset", Map.of("email", nobody), "en").statusCode())
        .isEqualTo(202);

    await().during(Duration.ofMillis(500)).until(() -> sentTo(nobody).isEmpty());
  }

  @Test
  void theLinkGoesOutInTheCallersLanguage() throws Exception {
    Mail mail = askAndCatch("si");

    assertThat(mail.template()).isEqualTo("password-reset");
    assertThat(mail.language()).isEqualTo(Locale.forLanguageTag("si"));
    assertThat(mail.args()[0]).isEqualTo(email);
    assertThat(tokenOf(mail)).startsWith(shop.tenant() + ".");
  }

  @Test
  void aNewPasswordFromTheLinkSignsThePersonOutEverywhere() throws Exception {
    HttpResponse<String> before = signIn(OLD);
    String access = JSON.readTree(before.body()).get("accessToken").asString();
    String refresh = cookie(before);
    String token = tokenOf(askAndCatch("en"));

    assertThat(confirm(token, NEW).statusCode()).isEqualTo(204);

    assertThat(signIn(OLD).statusCode()).as("the old password").isEqualTo(401);
    assertThat(signIn(NEW).statusCode()).as("the new password").isEqualTo(200);
    assertThat(withAccessToken(access).statusCode())
        .as("an access token from before")
        .isEqualTo(401);
    assertThat(refresh(refresh).statusCode()).as("a refresh token from before").isEqualTo(401);
  }

  @Test
  void aLinkWorksOnceAndNotAfterItExpires() throws Exception {
    String token = tokenOf(askAndCatch("en"));
    assertThat(confirm(token, NEW).statusCode()).isEqualTo(204);
    assertThat(code(confirm(token, "Another long password 3"))).isEqualTo("AUTH-009");

    // Past the one-a-minute limit without waiting: the earlier link is made older.
    owner
        .sql(
            "update account_link set created_at = now() - interval '2 minutes' where user_id = :id")
        .param("id", nimal)
        .update();
    String later = tokenOf(askAndCatch("en"));
    owner
        .sql("update account_link set expires_at = now() - interval '1 minute' where user_id = :id")
        .param("id", nimal)
        .update();
    assertThat(code(confirm(later, NEW))).isEqualTo("AUTH-009");
    assertThat(code(confirm("not-a-link", NEW))).isEqualTo("AUTH-009");
  }

  @Test
  void aPasswordThePolicyRefusesLeavesTheLinkUsable() throws Exception {
    String token = tokenOf(askAndCatch("en"));

    HttpResponse<String> refused = confirm(token, "short");

    assertThat(refused.statusCode()).isEqualTo(400);
    JsonNode problem = JSON.readTree(refused.body());
    assertThat(problem.get("code").asString()).isEqualTo("VAL-001");
    assertThat(problem.toString()).contains("newPassword");
    assertThat(confirm(token, NEW).statusCode()).isEqualTo(204);
  }

  @Test
  void askingAgainWithinAMinuteSendsNothingMore() throws Exception {
    askAndCatch("en");

    assertThat(post("/api/v1/auth/password-reset", Map.of("email", email), "en").statusCode())
        .isEqualTo(202);

    await().during(Duration.ofMillis(500)).until(() -> sentTo(email).size() == 1);
  }

  // ---- HTTP -----------------------------------------------------------------------------------

  HttpResponse<String> signIn(String password) throws Exception {
    return post("/api/v1/auth/login", Map.of("email", email, "password", password), "en");
  }

  HttpResponse<String> confirm(String token, String password) throws Exception {
    return post(
        "/api/v1/auth/password-reset/confirm",
        Map.of("token", token, "newPassword", password),
        "en");
  }

  HttpResponse<String> post(String path, Map<String, String> body, String language)
      throws Exception {
    return send(
        request(path)
            .header("Content-Type", "application/json")
            .header("Accept-Language", language)
            .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body))));
  }

  HttpResponse<String> withAccessToken(String token) throws Exception {
    return send(
        request("/api/v1/auth/mfa/setup")
            .header("Authorization", "Bearer " + token)
            .POST(HttpRequest.BodyPublishers.noBody()));
  }

  HttpResponse<String> refresh(String token) throws Exception {
    return send(
        request("/api/v1/auth/refresh")
            .header("Cookie", RefreshCookie.NAME + "=" + token)
            .header("Origin", ADMIN)
            .POST(HttpRequest.BodyPublishers.noBody()));
  }

  HttpRequest.Builder request(String path) {
    int n = ADDRESSES.incrementAndGet();
    return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
        .header("Accept", "application/json")
        .header("X-Forwarded-For", "203.0.113." + (n % 250 + 1));
  }

  static HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
  }

  static String cookie(HttpResponse<String> response) {
    String pair = response.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
    return pair.substring(pair.indexOf('=') + 1);
  }

  static String code(HttpResponse<String> response) {
    return JSON.readTree(response.body()).get("code").asString();
  }
}
