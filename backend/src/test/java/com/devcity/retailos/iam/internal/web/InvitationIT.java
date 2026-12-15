package com.devcity.retailos.iam.internal.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.devcity.retailos.WebIntegrationTest;
import com.devcity.retailos.iam.internal.service.InvitationService;
import com.devcity.retailos.platform.error.DomainException;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * AUTN-15, with the application logged in as {@code retailos_app}: an invitation e-mails a one-time
 * link, valid for 7 days, with which the person sets their first password; a newer invitation
 * replaces an older one; someone whose role needs two-step sign-in sets it up at their first
 * sign-in. E-mails are caught here instead of sent.
 */
class InvitationIT extends WebIntegrationTest {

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
  static final String PASSWORD = "Mirissa beach at dusk 4";
  static final AtomicInteger ADDRESSES = new AtomicInteger();

  @Autowired InvitationService invitations;

  TestShop shop;
  UUID kumari;
  String email;

  @BeforeEach
  void anInvitedPerson() {
    shop = TestShop.create(owner, "Invite shop " + UUID.randomUUID(), "CMB01");
    kumari = person("Kumari Silva", "sale.create");
    email = emailOf(kumari);
  }

  UUID person(String name, String... permissions) {
    UUID user = shop.user(name);
    shop.grant(user, shop.role("Role " + UUID.randomUUID(), permissions), null);
    owner
        .sql("update app_user set email = :email where id = :id")
        .param("email", "i." + UUID.randomUUID() + "@invite.test")
        .param("id", user)
        .update();
    return user;
  }

  String emailOf(UUID user) {
    return owner
        .sql("select email from app_user where id = :id")
        .param("id", user)
        .query(String.class)
        .single();
  }

  /** Invites the person and returns the e-mail that went out. */
  Mail invite(UUID user) {
    String to = emailOf(user);
    int before = sentTo(to).size();
    assertThat(invitations.invite(shop.tenant(), user, Locale.ENGLISH)).isTrue();
    await().atMost(Duration.ofSeconds(10)).until(() -> sentTo(to).size() > before);
    return sentTo(to).getLast();
  }

  static List<Mail> sentTo(String address) {
    return Outbox.SENT.stream().filter(mail -> mail.to().equals(address)).toList();
  }

  static String tokenOf(Mail mail) {
    String link = String.valueOf(mail.args()[2]);
    assertThat(link).startsWith("http://localhost:5173/accept-invitation#token=");
    return link.substring(link.indexOf("#token=") + "#token=".length());
  }

  @Test
  void anInvitationSetsTheFirstPassword() throws Exception {
    Mail mail = invite(kumari);
    assertThat(mail.template()).isEqualTo("invitation");
    assertThat(mail.args()[0]).isEqualTo("Kumari Silva");
    assertThat(String.valueOf(mail.args()[1])).startsWith("Invite shop ");
    String token = tokenOf(mail);

    HttpResponse<String> weak = accept(token, "short");
    assertThat(weak.statusCode()).isEqualTo(400);
    assertThat(weak.body()).contains("VAL-001").contains("password");

    assertThat(accept(token, PASSWORD).statusCode()).isEqualTo(204);
    assertThat(signIn(email).statusCode()).isEqualTo(200);
    assertThat(code(accept(token, PASSWORD))).as("the same link twice").isEqualTo("AUTH-009");
  }

  @Test
  void aNewerInvitationReplacesTheOlderOne() throws Exception {
    String first = tokenOf(invite(kumari));
    // Past the one-a-minute limit without waiting: the first link is made older.
    owner
        .sql(
            "update account_link set created_at = now() - interval '2 minutes' where user_id = :id")
        .param("id", kumari)
        .update();
    String second = tokenOf(invite(kumari));

    assertThat(code(accept(first, PASSWORD))).isEqualTo("AUTH-009");
    assertThat(accept(second, PASSWORD).statusCode()).isEqualTo(204);
  }

  @Test
  void anExpiredInvitationOrAResetLinkDoesntWork() throws Exception {
    String token = tokenOf(invite(kumari));

    assertThat(
            code(
                post(
                    "/api/v1/auth/password-reset/confirm",
                    Map.of("token", token, "newPassword", PASSWORD))))
        .as("an invitation isn't a password reset")
        .isEqualTo("AUTH-009");
    owner
        .sql("update account_link set expires_at = now() - interval '1 minute' where user_id = :id")
        .param("id", kumari)
        .update();
    assertThat(code(accept(token, PASSWORD))).isEqualTo("AUTH-009");
  }

  @Test
  void someoneWhoseRoleNeedsTwoStepSetsItUpAtTheirFirstSignIn() throws Exception {
    UUID sunil = person("Sunil Fernando", "tenant.settings");
    String token = tokenOf(invite(sunil));

    assertThat(accept(token, PASSWORD).statusCode()).isEqualTo(204);

    JsonNode signedIn = JSON.readTree(signIn(emailOf(sunil)).body());
    assertThat(signedIn.get("twoStepSetupRequired").asBoolean()).isTrue();
  }

  @Test
  void someoneWithoutAnEmailCantBeInvited() {
    UUID noEmail = shop.user("No E-mail");

    assertThatThrownBy(() -> invitations.invite(shop.tenant(), noEmail, Locale.ENGLISH))
        .isInstanceOf(DomainException.class);
  }

  // ---- HTTP -----------------------------------------------------------------------------------

  HttpResponse<String> accept(String token, String password) throws Exception {
    return post("/api/v1/auth/invitations/accept", Map.of("token", token, "password", password));
  }

  HttpResponse<String> signIn(String address) throws Exception {
    return post("/api/v1/auth/login", Map.of("email", address, "password", PASSWORD));
  }

  HttpResponse<String> post(String path, Map<String, String> body) throws Exception {
    int n = ADDRESSES.incrementAndGet();
    HttpRequest request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .header("X-Forwarded-For", "198.51.100." + (n % 250 + 1))
            .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)))
            .build();
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
  }

  static String code(HttpResponse<String> response) {
    return JSON.readTree(response.body()).get("code").asString();
  }
}
