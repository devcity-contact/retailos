package com.devcity.retailos.tenancy.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.WebIntegrationTest;
import com.devcity.retailos.iam.Permission;
import com.devcity.retailos.iam.internal.service.AccessTokens;
import com.devcity.retailos.testdata.TestShop;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * BIZ-04 over HTTP, with the application logged in as {@code retailos_app}: the owner records each
 * onboarding step as done or skipped, and the wizard opens again at the next pending one.
 */
class OnboardingIT extends WebIntegrationTest {

  static final JsonMapper JSON = JsonMapper.builder().build();

  @Autowired AccessTokens tokens;

  TestShop shop;
  String owner;
  String branchOwner;
  String cashier;

  @BeforeEach
  void aShop() {
    shop =
        TestShop.create(WebIntegrationTest.owner, "Onboarding shop " + UUID.randomUUID(), "CMB01");
    owner =
        tokenFor(
            person(
                null,
                Arrays.stream(Permission.values()).map(Permission::key).toArray(String[]::new)));
    branchOwner = tokenFor(person(shop.branch(), "tenant.settings"));
    cashier = tokenFor(person(null, "sale.create"));
  }

  @Test
  void aNewShopStartsAtTheFirstStep() throws Exception {
    JsonNode progress = json(send("GET", "/api/v1/onboarding", owner, null), 200);

    assertThat(statuses(progress))
        .containsExactly(
            "BUSINESS PENDING",
            "TAX PENDING",
            "BRANCH PENDING",
            "REGISTER PENDING",
            "PRODUCTS PENDING",
            "STAFF PENDING");
    assertThat(progress.get("next").asString()).isEqualTo("BUSINESS");
    assertThat(progress.get("finished").asBoolean()).isFalse();
  }

  @Test
  void theWizardResumesAtTheNextPendingStepUntilEveryStepIsDoneOrSkipped() throws Exception {
    json(send("PUT", "/api/v1/onboarding/BUSINESS", owner, "{\"status\":\"DONE\"}"), 200);
    JsonNode afterTax =
        json(send("PUT", "/api/v1/onboarding/TAX", owner, "{\"status\":\"SKIPPED\"}"), 200);

    assertThat(afterTax.get("next").asString()).isEqualTo("BRANCH");
    assertThat(afterTax.get("steps").get(1).get("status").asString()).isEqualTo("SKIPPED");
    assertThat(afterTax.get("steps").get(1).get("at").isNull()).isFalse();
    JsonNode reread = json(send("GET", "/api/v1/onboarding", owner, null), 200);
    assertThat(reread.get("next").asString()).as("saved between visits").isEqualTo("BRANCH");

    JsonNode changedMind =
        json(send("PUT", "/api/v1/onboarding/TAX", owner, "{\"status\":\"DONE\"}"), 200);
    assertThat(changedMind.get("steps").get(1).get("status").asString()).isEqualTo("DONE");

    for (String step : List.of("BRANCH", "REGISTER", "PRODUCTS", "STAFF")) {
      json(send("PUT", "/api/v1/onboarding/" + step, owner, "{\"status\":\"DONE\"}"), 200);
    }
    JsonNode finished = json(send("GET", "/api/v1/onboarding", owner, null), 200);
    assertThat(finished.get("finished").asBoolean()).isTrue();
    assertThat(finished.path("next").asString(null)).isNull();
  }

  @Test
  void onlyAnOwnerSeesOrRecordsTheProgress() throws Exception {
    assertThat(send("GET", "/api/v1/onboarding", cashier, null).statusCode()).isEqualTo(403);
    assertThat(
            send("PUT", "/api/v1/onboarding/BUSINESS", cashier, "{\"status\":\"DONE\"}")
                .statusCode())
        .isEqualTo(403);
    assertThat(
            send("PUT", "/api/v1/onboarding/BUSINESS", branchOwner, "{\"status\":\"DONE\"}")
                .statusCode())
        .isEqualTo(403);
  }

  @Test
  void anUnknownStepOrStatusIsRefused() throws Exception {
    JsonNode step =
        json(send("PUT", "/api/v1/onboarding/PAYROLL", owner, "{\"status\":\"DONE\"}"), 400);
    JsonNode status =
        json(send("PUT", "/api/v1/onboarding/BUSINESS", owner, "{\"status\":\"MAYBE\"}"), 400);

    assertThat(step.get("errors").get(0).get("field").asString()).isEqualTo("step");
    assertThat(status.get("errors").get(0).get("field").asString()).isEqualTo("status");
  }

  // ---- Helpers --------------------------------------------------------------------------------

  static List<String> statuses(JsonNode progress) {
    List<String> statuses = new ArrayList<>();
    progress
        .get("steps")
        .forEach(s -> statuses.add(s.get("step").asString() + " " + s.get("status").asString()));
    return statuses;
  }

  static JsonNode json(HttpResponse<String> response, int status) {
    assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
    return JSON.readTree(response.body());
  }

  UUID person(UUID branch, String... permissions) {
    UUID user = shop.user("Person " + UUID.randomUUID());
    shop.grant(user, shop.role("Role " + UUID.randomUUID(), permissions), branch);
    return user;
  }

  String tokenFor(UUID user) {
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

  HttpResponse<String> send(String method, String path, String token, String body)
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
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
  }
}
