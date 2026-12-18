package com.devcity.retailos.tenancy.internal.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.devcity.retailos.WebIntegrationTest;
import com.devcity.retailos.platform.mail.Mail;
import com.devcity.retailos.platform.mail.MailSender;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * BIZ-01, with the application logged in as {@code retailos_app}: sign-up creates a shop, its
 * reference data, its first branch and its owner in one transaction; the owner signs in only after
 * opening the e-mailed link, and signing in before then sends a new one. E-mails are caught here
 * instead of sent.
 */
class SignUpIT extends WebIntegrationTest {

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

  String business;
  String email;

  @BeforeEach
  void aNewBusiness() {
    business = "Sign-up shop " + UUID.randomUUID();
    email = "Owner." + UUID.randomUUID() + "@signup.test";
  }

  Map<String, String> form() {
    Map<String, String> form = new HashMap<>();
    form.put("businessName", business);
    form.put("ownerName", "Anura Jayasinghe");
    form.put("email", email);
    form.put("password", PASSWORD);
    form.put("branchName", "Galle Road");
    return form;
  }

  /** Signs up and returns the new shop's id. */
  UUID signUp(Map<String, String> form) throws Exception {
    HttpResponse<String> answer = post("/api/v1/signup", form, "en");
    assertThat(answer.statusCode()).as(answer.body()).isEqualTo(201);
    return UUID.fromString(JSON.readTree(answer.body()).get("tenantId").asString());
  }

  /** Waits for the next e-mail to the address after the ones already sent, and returns it. */
  static Mail nextMailTo(String address, int before) {
    await().atMost(Duration.ofSeconds(10)).until(() -> sentTo(address).size() > before);
    return sentTo(address).getLast();
  }

  static List<Mail> sentTo(String address) {
    return Outbox.SENT.stream().filter(mail -> mail.to().equals(address)).toList();
  }

  static String tokenOf(Mail mail) {
    String link = String.valueOf(mail.args()[2]);
    assertThat(link).startsWith("http://localhost:5173/confirm-email#token=");
    return link.substring(link.indexOf("#token=") + "#token=".length());
  }

  @Test
  void signUpCreatesTheShopItsFirstBranchAndItsOwner() throws Exception {
    UUID tenant = signUp(form());

    Map<String, Object> shop =
        owner
            .sql("select name, status, plan from tenant where id = :t")
            .param("t", tenant)
            .query()
            .singleRow();
    assertThat(shop).containsEntry("name", business).containsEntry("status", "TRIAL");
    assertThat(shop).containsEntry("plan", "LITE");
    java.time.LocalDate trialEnd =
        owner
            .sql("select paid_until from tenant where id = :t")
            .param("t", tenant)
            .query(java.time.LocalDate.class)
            .single();
    assertThat(trialEnd)
        .as("the trial ends in 30 days (BIZ-07)")
        .isEqualTo(java.time.LocalDate.now(java.time.ZoneId.of("Asia/Colombo")).plusDays(30));
    List<String> branches =
        owner
            .sql("select code || ' ' || name from branch where tenant_id = :t")
            .param("t", tenant)
            .query(String.class)
            .list();
    assertThat(branches).containsExactly("MAIN Galle Road");
    List<String> builtIn =
        owner
            .sql("select name from role where tenant_id = :t and builtin order by name")
            .param("t", tenant)
            .query(String.class)
            .list();
    assertThat(builtIn).hasSize(6).contains("Owner", "Cashier");
    Map<String, Object> person =
        owner
            .sql(
                """
                select u.full_name, u.email_unverified, r.name as role, ur.branch_id
                  from app_user u
                  join user_role ur on ur.tenant_id = u.tenant_id and ur.user_id = u.id
                  join role r on r.tenant_id = ur.tenant_id and r.id = ur.role_id
                 where u.tenant_id = :t
                """)
            .param("t", tenant)
            .query()
            .singleRow();
    assertThat(person)
        .containsEntry("full_name", "Anura Jayasinghe")
        .containsEntry("email_unverified", true)
        .containsEntry("role", "Owner");
    assertThat(person.get("branch_id")).as("every branch").isNull();
    List<String> audited =
        owner
            .sql("select action from audit_log where tenant_id = :t order by seq")
            .param("t", tenant)
            .query(String.class)
            .list();
    assertThat(audited).contains("tenant.created", "user.created", "email_confirmation.sent");

    Mail mail = nextMailTo(email, 0);
    assertThat(mail.template()).isEqualTo("email-confirmation");
    assertThat(mail.args()[0]).isEqualTo("Anura Jayasinghe");
    assertThat(mail.args()[1]).isEqualTo(business);
    tokenOf(mail);
  }

  @Test
  void theFirstBranchTakesTheCodeGivenAndTheEmailComesInTheAskedLanguage() throws Exception {
    Map<String, String> form = form();
    form.put("branchCode", "GLE01");
    HttpResponse<String> answer = post("/api/v1/signup", form, "si");
    assertThat(answer.statusCode()).as(answer.body()).isEqualTo(201);
    UUID tenant = UUID.fromString(JSON.readTree(answer.body()).get("tenantId").asString());

    String code =
        owner
            .sql("select code from branch where tenant_id = :t")
            .param("t", tenant)
            .query(String.class)
            .single();
    assertThat(code).isEqualTo("GLE01");
    assertThat(nextMailTo(email, 0).language().getLanguage()).isEqualTo("si");

    form.put("branchCode", "gle-01");
    assertThat(post("/api/v1/signup", form, "en").body())
        .contains("VAL-001")
        .contains("branchCode");
  }

  @Test
  void theOwnerSignsInOnlyAfterOpeningTheLink() throws Exception {
    signUp(form());
    String first = tokenOf(nextMailTo(email, 0));

    assertThat(code(signIn(email))).isEqualTo("AUTH-015");
    // A new link at most once a minute: the first is made older to get one without waiting.
    owner
        .sql(
            "update account_link set created_at = now() - interval '2 minutes'"
                + " where user_id = (select id from app_user where lower(email) = lower(:e))")
        .param("e", email)
        .update();
    HttpResponse<String> refused = signIn(email);
    assertThat(code(refused)).isEqualTo("AUTH-015");
    String second = tokenOf(nextMailTo(email, 1));
    assertThat(second).isNotEqualTo(first);

    assertThat(code(verify(first))).as("the replaced link").isEqualTo("AUTH-009");
    assertThat(verify(second).statusCode()).isEqualTo(204);
    assertThat(signIn(email).statusCode()).isEqualTo(200);
    assertThat(code(verify(second))).as("the same link twice").isEqualTo("AUTH-009");
  }

  @Test
  void aPasswordResetLinkConfirmsTheAddressToo() throws Exception {
    signUp(form());
    nextMailTo(email, 0);
    int before = sentTo(email).size();

    assertThat(post("/api/v1/auth/password-reset", Map.of("email", email), "en").statusCode())
        .isEqualTo(202);
    Mail reset = nextMailTo(email, before);
    assertThat(reset.template()).isEqualTo("password-reset");
    String link = String.valueOf(reset.args()[1]);
    String token = link.substring(link.indexOf("#token=") + "#token=".length());
    String newPassword = "Kandy lake at sunrise 7";
    assertThat(
            post(
                    "/api/v1/auth/password-reset/confirm",
                    Map.of("token", token, "newPassword", newPassword),
                    "en")
                .statusCode())
        .isEqualTo(204);

    assertThat(
            post("/api/v1/auth/login", Map.of("email", email, "password", newPassword), "en")
                .statusCode())
        .isEqualTo(200);
  }

  @Test
  void anEmailAnotherAccountHasIsRefusedAndNothingIsCreated() throws Exception {
    signUp(form());
    String second = "Second " + business;
    Map<String, String> again = form();
    again.put("businessName", second);
    again.put("email", email.toUpperCase());

    HttpResponse<String> refused = post("/api/v1/signup", again, "en");

    assertThat(refused.statusCode()).isEqualTo(400);
    assertThat(refused.body()).contains("VAL-001").contains("EMAIL_TAKEN");
    assertThat(shopsNamed(second)).isZero();
  }

  @Test
  void aWeakPasswordIsRefusedAndNothingIsCreated() throws Exception {
    Map<String, String> form = form();
    form.put("password", "short");

    HttpResponse<String> refused = post("/api/v1/signup", form, "en");

    assertThat(refused.statusCode()).isEqualTo(400);
    assertThat(refused.body()).contains("VAL-001").contains("password");
    assertThat(shopsNamed(business)).isZero();
  }

  @Test
  void anUnknownOrMadeUpLinkIsRefused() throws Exception {
    assertThat(code(verify("not-a-token"))).isEqualTo("AUTH-009");
    assertThat(code(verify(UUID.randomUUID() + "." + UUID.randomUUID()))).isEqualTo("AUTH-009");
  }

  // ---- Helpers --------------------------------------------------------------------------------

  int shopsNamed(String name) {
    return owner
        .sql("select count(*) from tenant where name = :n")
        .param("n", name)
        .query(Integer.class)
        .single();
  }

  static String code(HttpResponse<String> answer) throws Exception {
    JsonNode body = JSON.readTree(answer.body());
    return body.has("code") ? body.get("code").asString() : answer.statusCode() + " " + body;
  }

  HttpResponse<String> verify(String token) throws Exception {
    return post("/api/v1/signup/verify", Map.of("token", token), "en");
  }

  HttpResponse<String> signIn(String address) throws Exception {
    return post("/api/v1/auth/login", Map.of("email", address, "password", PASSWORD), "en");
  }

  HttpResponse<String> post(String path, Map<String, String> body, String language)
      throws Exception {
    int n = ADDRESSES.incrementAndGet();
    HttpRequest request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Accept", "application/json")
            .header("Accept-Language", language)
            .header("Content-Type", "application/json")
            .header("X-Forwarded-For", "198.51.100." + (n % 250 + 1))
            .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)))
            .build();
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
  }
}
