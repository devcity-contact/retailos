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
 * DEVC-01 over HTTP, with the application logged in as {@code retailos_app}: branches and their
 * registers, and who may see and change them.
 */
class BranchesIT extends WebIntegrationTest {

  static final JsonMapper JSON = JsonMapper.builder().build();

  @Autowired AccessTokens tokens;

  TestShop shop;
  UUID colombo;
  UUID kandy;
  String owner;
  String lead;
  String cashier;

  @BeforeEach
  void aShopWithTwoBranches() {
    shop = TestShop.create(WebIntegrationTest.owner, "Branch shop " + UUID.randomUUID(), "CMB01");
    colombo = shop.branch();
    kandy = shop.branch("KDY01");
    owner =
        tokenFor(
            person(
                null,
                Arrays.stream(Permission.values()).map(Permission::key).toArray(String[]::new)));
    lead = tokenFor(person(colombo, "device.manage"));
    cashier = tokenFor(person(null, "sale.create"));
  }

  // ---- Branches -------------------------------------------------------------------------------

  @Test
  void anOwnerSeesEveryBranchADeviceManagerOnlyTheirs() throws Exception {
    JsonNode all = json(send("GET", "/api/v1/branches", owner, null, null), 200);
    JsonNode theirs = json(send("GET", "/api/v1/branches", lead, null, null), 200);

    assertThat(codes(all)).containsExactly("CMB01", "KDY01");
    assertThat(all.get(0).get("timeZone").asString()).isEqualTo("Asia/Colombo");
    assertThat(codes(theirs)).containsExactly("CMB01");
    assertThat(send("GET", "/api/v1/branches", cashier, null, null).statusCode()).isEqualTo(403);
  }

  @Test
  void anOwnerAddsABranchWithACodeNoOtherHas() throws Exception {
    HttpResponse<String> made =
        send(
            "POST",
            "/api/v1/branches",
            owner,
            "{\"code\":\"GAL01\",\"name\":\"Galle\",\"address\":\"12 Church"
                + " St\",\"phone\":\"0912234567\"}",
            null);

    assertThat(made.statusCode()).as(made.body()).isEqualTo(201);
    JsonNode branch = JSON.readTree(made.body());
    assertThat(branch.get("phone").asString()).isEqualTo("0912234567");
    assertThat(made.headers().firstValue("ETag")).hasValue("\"0\"");
    assertThat(made.headers().firstValue("Location"))
        .hasValueSatisfying(
            l -> assertThat(l).endsWith("/api/v1/branches/" + branch.get("id").asString()));

    JsonNode taken =
        json(
            send(
                "POST", "/api/v1/branches", owner, "{\"code\":\"KDY01\",\"name\":\"Again\"}", null),
            400);
    assertThat(taken.get("errors").get(0).get("code").asString()).isEqualTo("CODE_TAKEN");
    json(
        send("POST", "/api/v1/branches", owner, "{\"code\":\"gal 2\",\"name\":\"Bad\"}", null),
        400);
    assertThat(
            send("POST", "/api/v1/branches", lead, "{\"code\":\"MTR01\",\"name\":\"Matara\"}", null)
                .statusCode())
        .isEqualTo(403);
  }

  @Test
  void anOwnerChangesABranchButNotItsCode() throws Exception {
    HttpResponse<String> changed =
        send(
            "PUT",
            "/api/v1/branches/" + kandy,
            owner,
            "{\"name\":\"Kandy City\",\"address\":\"Dalada Vidiya\"}",
            "\"0\"");

    assertThat(changed.statusCode()).as(changed.body()).isEqualTo(200);
    JsonNode branch = JSON.readTree(changed.body());
    assertThat(branch.get("name").asString()).isEqualTo("Kandy City");
    assertThat(branch.get("code").asString()).isEqualTo("KDY01");
    assertThat(changed.headers().firstValue("ETag")).hasValue("\"1\"");
    assertThat(
            send("PUT", "/api/v1/branches/" + kandy, owner, "{\"name\":\"Again\"}", "\"0\"")
                .statusCode())
        .isEqualTo(412);
  }

  // ---- Registers ------------------------------------------------------------------------------

  @Test
  void aDeviceManagerRunsTheirBranchsRegistersOnly() throws Exception {
    JsonNode registers =
        json(send("GET", "/api/v1/branches/" + colombo + "/registers", lead, null, null), 200);
    assertThat(codes(registers)).containsExactly("R01");
    assertThat(registers.get(0).get("active").asBoolean()).isTrue();
    assertThat(
            send("GET", "/api/v1/branches/" + kandy + "/registers", lead, null, null).statusCode())
        .isEqualTo(403);
    assertThat(
            send(
                    "POST",
                    "/api/v1/branches/" + kandy + "/registers",
                    lead,
                    "{\"code\":\"R01\"}",
                    null)
                .statusCode())
        .isEqualTo(403);

    HttpResponse<String> made =
        send(
            "POST",
            "/api/v1/branches/" + colombo + "/registers",
            lead,
            "{\"code\":\"R02\",\"name\":\"Pharmacy counter\"}",
            null);
    assertThat(made.statusCode()).as(made.body()).isEqualTo(201);
    JsonNode taken =
        json(
            send(
                "POST",
                "/api/v1/branches/" + colombo + "/registers",
                lead,
                "{\"code\":\"R01\"}",
                null),
            400);
    assertThat(taken.get("errors").get(0).get("code").asString()).isEqualTo("CODE_TAKEN");
    // Codes are unique in their branch: Kandy may have its own R01.
    assertThat(
            send(
                    "POST",
                    "/api/v1/branches/" + kandy + "/registers",
                    owner,
                    "{\"code\":\"R01\"}",
                    null)
                .statusCode())
        .isEqualTo(201);
  }

  @Test
  void aRegisterIsRenamedOrDeactivatedOnlyInItsOwnBranch() throws Exception {
    String colomboRegister = shop.register().toString();
    JsonNode kandyRegister =
        json(
            send(
                "POST",
                "/api/v1/branches/" + kandy + "/registers",
                owner,
                "{\"code\":\"R01\"}",
                null),
            201);

    HttpResponse<String> off =
        send(
            "PUT",
            "/api/v1/registers/" + colomboRegister,
            lead,
            "{\"name\":\"Front till\",\"active\":false}",
            "\"0\"");
    assertThat(off.statusCode()).as(off.body()).isEqualTo(200);
    assertThat(JSON.readTree(off.body()).get("active").asBoolean()).isFalse();
    assertThat(off.headers().firstValue("ETag")).hasValue("\"1\"");

    HttpResponse<String> elsewhere =
        send(
            "PUT",
            "/api/v1/registers/" + kandyRegister.get("id").asString(),
            lead,
            "{\"active\":false}",
            "\"0\"");
    assertThat(elsewhere.statusCode()).isEqualTo(403);
    assertThat(JSON.readTree(elsewhere.body()).get("detail").asString()).contains("device.manage");
    assertThat(
            send(
                    "PUT",
                    "/api/v1/registers/" + UUID.randomUUID(),
                    lead,
                    "{\"active\":true}",
                    "\"0\"")
                .statusCode())
        .isEqualTo(404);
  }

  @Test
  void changesAreAudited() throws Exception {
    send("POST", "/api/v1/branches", owner, "{\"code\":\"NEG01\",\"name\":\"Negombo\"}", null);
    send("POST", "/api/v1/branches/" + colombo + "/registers", lead, "{\"code\":\"R03\"}", null);

    assertThat(
            WebIntegrationTest.owner
                .sql("select action from audit_log where tenant_id = :t order by seq")
                .param("t", shop.tenant())
                .query(String.class)
                .list())
        .containsExactly("branch.created", "register.created");
  }

  // ---- Helpers --------------------------------------------------------------------------------

  static List<String> codes(JsonNode list) {
    List<String> codes = new ArrayList<>();
    list.forEach(item -> codes.add(item.get("code").asString()));
    return codes;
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
