package com.devcity.retailos.tenancy.internal.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devcity.retailos.WebIntegrationTest;
import com.devcity.retailos.iam.Permission;
import com.devcity.retailos.iam.internal.service.AccessTokens;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.tenancy.TenancyApi;
import com.devcity.retailos.tenancy.TenancyError;
import com.devcity.retailos.tenancy.internal.service.AccountStatusJob;
import com.devcity.retailos.testdata.TestShop;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * BIZ-07 with the application logged in as {@code retailos_app}: the job moves a shop into grace
 * after {@code paid_until}, locks it 14 days later and makes it active again once paid; a locked
 * shop reads but can't change anything ({@code 403 TEN-002}), and its registers can't open a shift.
 */
class AccountStatusIT extends WebIntegrationTest {

  static final JsonMapper JSON = JsonMapper.builder().build();
  static final LocalDate TODAY = LocalDate.now(ZoneId.of("Asia/Colombo"));

  @Autowired AccountStatusJob job;
  @Autowired AccessTokens tokens;
  @Autowired TenancyApi tenancy;

  @Test
  void theJobMovesEachShopByItsPaidUntilAndAuditsIt() {
    TestShop trialOver = shop("TRIAL", TODAY.minusDays(2));
    TestShop longUnpaid = shop("ACTIVE", TODAY.minusDays(20));
    TestShop paidAgain = shop("LOCKED", TODAY.plusDays(10));
    TestShop onTrial = shop("TRIAL", TODAY.plusDays(5));
    TestShop suspended = shop("SUSPENDED", TODAY.minusDays(60));

    job.update();

    assertThat(status(trialOver)).isEqualTo("GRACE");
    assertThat(status(longUnpaid)).isEqualTo("LOCKED");
    assertThat(status(paidAgain)).isEqualTo("ACTIVE");
    assertThat(status(onTrial)).isEqualTo("TRIAL");
    assertThat(status(suspended)).isEqualTo("SUSPENDED");
    assertThat(audited(trialOver)).containsExactly("TRIAL GRACE");
    assertThat(audited(longUnpaid)).containsExactly("ACTIVE LOCKED");
    assertThat(audited(onTrial)).isEmpty();

    job.update();
    assertThat(audited(trialOver)).as("nothing new the second time").hasSize(1);
  }

  @Test
  void aLockedShopReadsButChangesNothing() throws Exception {
    TestShop shop = shop("LOCKED", TODAY.minusDays(20));
    String owner = ownerOf(shop);

    HttpResponse<String> read = send("GET", "/api/v1/tenant", owner, null, null);
    HttpResponse<String> change =
        send("PUT", "/api/v1/tenant", owner, "{\"name\":\"Still trading\"}", "\"0\"");
    HttpResponse<String> signOut =
        send("POST", "/api/v1/auth/logout", owner, "{\"refreshToken\":\"none\"}", null);

    assertThat(read.statusCode()).as(read.body()).isEqualTo(200);
    assertThat(change.statusCode()).as(change.body()).isEqualTo(403);
    assertThat(JSON.readTree(change.body()).get("code").asString()).isEqualTo("TEN-002");
    assertThat(signOut.body()).as("signing out still works").doesNotContain("TEN-002");
    assertThat(jdbcOwner("select name from tenant where id = :t", shop.tenant(), String.class))
        .doesNotContain("Still trading");
  }

  @Test
  void aShopInGraceStillChangesThingsAndSeesWhenGraceEnds() throws Exception {
    TestShop shop = shop("GRACE", TODAY.minusDays(3));
    String owner = ownerOf(shop);

    HttpResponse<String> change =
        send("PUT", "/api/v1/tenant", owner, "{\"name\":\"Paying soon\"}", "\"0\"");
    JsonNode plan = JSON.readTree(send("GET", "/api/v1/tenant/plan", owner, null, null).body());

    assertThat(change.statusCode()).as(change.body()).isEqualTo(200);
    assertThat(plan.get("graceEndsOn").asString())
        .isEqualTo(TODAY.minusDays(3).plusDays(14).toString());
    assertThat(plan.path("trialEndsOn").isNull() || plan.path("trialEndsOn").isMissingNode())
        .isTrue();
  }

  @Test
  void aShopOnTrialSeesWhenItEnds() throws Exception {
    TestShop shop = shop("TRIAL", TODAY.plusDays(12));

    JsonNode plan =
        JSON.readTree(send("GET", "/api/v1/tenant/plan", ownerOf(shop), null, null).body());

    assertThat(plan.get("trialEndsOn").asString()).isEqualTo(TODAY.plusDays(12).toString());
  }

  @Test
  void aLockedShopsRegistersCantOpenAShift() {
    TestShop locked = shop("LOCKED", TODAY.minusDays(20));
    TestShop grace = shop("GRACE", TODAY.minusDays(1));

    assertThatThrownBy(() ->
            asApp(
                locked.tenant(),
                db -> {
                  tenancy.requireCanOpenShift();
                  return null;
                }))
        .isInstanceOfSatisfying(
            DomainException.class,
            e -> assertThat(e.error()).isEqualTo(TenancyError.TENANT_LOCKED));
    assertThatCode(() ->
            asApp(
                grace.tenant(),
                db -> {
                  tenancy.requireCanOpenShift();
                  return null;
                }))
        .doesNotThrowAnyException();
  }

  // ---- Helpers --------------------------------------------------------------------------------

  TestShop shop(String status, LocalDate paidUntil) {
    TestShop shop =
        TestShop.create(WebIntegrationTest.owner, "Billing shop " + UUID.randomUUID(), "CMB01");
    WebIntegrationTest.owner
        .sql("update tenant set status = :s, paid_until = :p where id = :t")
        .param("s", status)
        .param("p", paidUntil)
        .param("t", shop.tenant())
        .update();
    return shop;
  }

  String status(TestShop shop) {
    return jdbcOwner("select status from tenant where id = :t", shop.tenant(), String.class);
  }

  List<String> audited(TestShop shop) {
    return WebIntegrationTest.owner
        .sql(
            "select (before ->> 'status') || ' ' || (after ->> 'status') from audit_log"
                + " where tenant_id = :t and action = 'tenant.status_changed' order by seq")
        .param("t", shop.tenant())
        .query(String.class)
        .list();
  }

  <T> T jdbcOwner(String sql, UUID tenant, Class<T> type) {
    return WebIntegrationTest.owner.sql(sql).param("t", tenant).query(type).single();
  }

  String ownerOf(TestShop shop) {
    UUID user = shop.user("Owner " + UUID.randomUUID());
    shop.grant(
        user,
        shop.role(
            "Role " + UUID.randomUUID(),
            Arrays.stream(Permission.values()).map(Permission::key).toArray(String[]::new)),
        null);
    int version =
        WebIntegrationTest.owner
            .sql("select token_version from app_user where id = :id")
            .param("id", user)
            .query(Integer.class)
            .single();
    return tokens
        .issue(new AccessTokens.Subject(user, shop.tenant(), null, null, List.of(), version))
        .value();
  }

  HttpResponse<String> send(String method, String path, String token, String body, String ifMatch)
      throws Exception {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Accept", "application/json")
            .header("Authorization", "Bearer " + token)
            .method(
                method,
                body == null
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(body));
    if (body != null) {
      request.header("Content-Type", "application/json");
    }
    if (ifMatch != null) {
      request.header("If-Match", ifMatch);
    }
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
  }
}
