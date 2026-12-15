package com.devcity.retailos.iam.internal.web;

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
 * AUTZ-07 over HTTP, with the application logged in as {@code retailos_app}: the users API, and who
 * sees and changes whom across two branches.
 */
class UsersIT extends WebIntegrationTest {

  static final JsonMapper JSON = JsonMapper.builder().build();

  @Autowired AccessTokens tokens;

  TestShop shop;
  UUID colombo;
  UUID kandy;
  UUID till;
  UUID owner;
  UUID colomboLead;
  UUID colomboStaff;
  UUID kandyStaff;
  UUID both;
  String ownerToken;
  String leadToken;

  @BeforeEach
  void aShopWithTwoBranches() {
    shop = TestShop.create(WebIntegrationTest.owner, "Users shop " + UUID.randomUUID(), "CMB01");
    colombo = shop.branch();
    kandy = shop.branch("KDY01");
    UUID everything =
        shop.role(
            "Owner",
            Arrays.stream(Permission.values()).map(Permission::key).toArray(String[]::new));
    till = shop.role("Till", "sale.create");
    owner = person("Anura Owner", everything, null);
    colomboLead = person("Chamari Lead", shop.role("Lead", "user.manage", "sale.create"), colombo);
    colomboStaff = person("Dilan Colombo", till, colombo);
    kandyStaff = person("Kasun Kandy", till, kandy);
    both = person("Bimal Both", till, colombo);
    shop.grant(both, till, kandy);
    ownerToken = tokenFor(owner);
    leadToken = tokenFor(colomboLead);
  }

  // ---- Listing --------------------------------------------------------------------------------

  @Test
  void anOwnerListsEveryone() throws Exception {
    JsonNode page = JSON.readTree(send("GET", "/api/v1/users", ownerToken, null, null).body());

    assertThat(names(page))
        .containsExactly(
            "Anura Owner", "Bimal Both", "Chamari Lead", "Dilan Colombo", "Kasun Kandy");
    JsonNode dilan = page.get("items").get(3);
    assertThat(dilan.get("status").asString()).isEqualTo("ACTIVE");
    assertThat(dilan.get("roles").get(0).get("roleName").asString()).isEqualTo("Till");
    assertThat(dilan.get("roles").get(0).get("branchId").asString()).isEqualTo(colombo.toString());
  }

  @Test
  void aBranchManagerListsOnlyTheirBranchsPeople() throws Exception {
    HttpResponse<String> response = send("GET", "/api/v1/users", leadToken, null, null);

    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    assertThat(names(JSON.readTree(response.body())))
        .containsExactly("Bimal Both", "Chamari Lead", "Dilan Colombo");
    assertThat(send("GET", "/api/v1/users?branchId=" + kandy, leadToken, null, null).statusCode())
        .isEqualTo(403);
  }

  @Test
  void filtersAndPages() throws Exception {
    assertThat(
            names(
                JSON.readTree(
                    send("GET", "/api/v1/users?branchId=" + kandy, ownerToken, null, null).body())))
        .containsExactly("Anura Owner", "Bimal Both", "Kasun Kandy");
    assertThat(
            names(
                JSON.readTree(send("GET", "/api/v1/users?q=KANDY", ownerToken, null, null).body())))
        .containsExactly("Kasun Kandy");

    JsonNode first =
        JSON.readTree(send("GET", "/api/v1/users?limit=2", ownerToken, null, null).body());
    assertThat(names(first)).containsExactly("Anura Owner", "Bimal Both");
    JsonNode second =
        JSON.readTree(
            send(
                    "GET",
                    "/api/v1/users?limit=2&cursor=" + first.get("nextCursor").asString(),
                    ownerToken,
                    null,
                    null)
                .body());
    assertThat(names(second)).containsExactly("Chamari Lead", "Dilan Colombo");
  }

  @Test
  void aCashierIsRefused() throws Exception {
    HttpResponse<String> refused = send("GET", "/api/v1/users", tokenFor(colomboStaff), null, null);

    assertThat(refused.statusCode()).isEqualTo(403);
    assertThat(JSON.readTree(refused.body()).get("code").asString()).isEqualTo("AUTH-003");
  }

  // ---- Adding ---------------------------------------------------------------------------------

  @Test
  void anOwnerAddsAndInvitesSomeone() throws Exception {
    String email = "new." + UUID.randomUUID() + "@example.lk";
    HttpResponse<String> made =
        send(
            "POST",
            "/api/v1/users",
            ownerToken,
            "{\"fullName\":\" Nimali Perera \",\"email\":\"%s\",\"language\":\"si\",\"roles\":[{\"roleId\":\"%s\",\"branchId\":\"%s\"}]}"
                .formatted(email, till, colombo),
            null);

    assertThat(made.statusCode()).as(made.body()).isEqualTo(201);
    JsonNode user = JSON.readTree(made.body());
    assertThat(user.get("fullName").asString()).isEqualTo("Nimali Perera");
    assertThat(user.get("status").asString()).isEqualTo("INVITED");
    assertThat(made.headers().firstValue("Location"))
        .hasValueSatisfying(
            l -> assertThat(l).endsWith("/api/v1/users/" + user.get("id").asString()));
    assertThat(
            WebIntegrationTest.owner
                .sql(
                    "select count(*) from account_link where user_id = :u and purpose ="
                        + " 'INVITATION'")
                .param("u", UUID.fromString(user.get("id").asString()))
                .query(Integer.class)
                .single())
        .isEqualTo(1);
  }

  @Test
  void someoneWithoutAnEmailUsesAPinOnly() throws Exception {
    HttpResponse<String> made =
        send("POST", "/api/v1/users", ownerToken, newUser("Pin Only", null, till, colombo), null);

    assertThat(made.statusCode()).as(made.body()).isEqualTo(201);
    assertThat(JSON.readTree(made.body()).get("status").asString()).isEqualTo("ACTIVE");
  }

  @Test
  void anEmailIsUsedOnce() throws Exception {
    String email = "twice." + UUID.randomUUID() + "@example.lk";
    send("POST", "/api/v1/users", ownerToken, newUser("First", email, till, colombo), null);

    HttpResponse<String> again =
        send(
            "POST",
            "/api/v1/users",
            ownerToken,
            newUser("Second", email.toUpperCase(), till, colombo),
            null);

    assertThat(again.statusCode()).isEqualTo(400);
    JsonNode error = JSON.readTree(again.body()).get("errors").get(0);
    assertThat(error.get("field").asString()).isEqualTo("email");
    assertThat(error.get("code").asString()).isEqualTo("EMAIL_TAKEN");
  }

  @Test
  void aBranchManagerAddsPeopleOnlyToTheirBranch() throws Exception {
    assertThat(
            send(
                    "POST",
                    "/api/v1/users",
                    leadToken,
                    newUser("In Colombo", null, till, colombo),
                    null)
                .statusCode())
        .isEqualTo(201);
    assertThat(
            send("POST", "/api/v1/users", leadToken, newUser("In Kandy", null, till, kandy), null)
                .statusCode())
        .isEqualTo(403);
  }

  // ---- One person, changing them ---------------------------------------------------------------

  @Test
  void aBranchManagerSeesOnlyTheirBranchsPeople() throws Exception {
    HttpResponse<String> mine = send("GET", "/api/v1/users/" + colomboStaff, leadToken, null, null);

    assertThat(mine.statusCode()).isEqualTo(200);
    assertThat(mine.headers().firstValue("ETag")).hasValue("\"0\"");
    assertThat(send("GET", "/api/v1/users/" + kandyStaff, leadToken, null, null).statusCode())
        .isEqualTo(404);
    assertThat(
            send("GET", "/api/v1/users/" + UUID.randomUUID(), ownerToken, null, null).statusCode())
        .isEqualTo(404);
  }

  @Test
  void anOwnerRenamesAndMovesSomeoneAndTheirTokensGoStale() throws Exception {
    int before = tokenVersion(colomboStaff);

    HttpResponse<String> changed =
        send(
            "PUT",
            "/api/v1/users/" + colomboStaff,
            ownerToken,
            "{\"fullName\":\"Dilan Silva\",\"roles\":[{\"roleId\":\"%s\",\"branchId\":\"%s\"}]}"
                .formatted(till, kandy),
            "\"0\"");

    assertThat(changed.statusCode()).as(changed.body()).isEqualTo(200);
    JsonNode user = JSON.readTree(changed.body());
    assertThat(user.get("fullName").asString()).isEqualTo("Dilan Silva");
    assertThat(user.get("roles").get(0).get("branchId").asString()).isEqualTo(kandy.toString());
    assertThat(changed.headers().firstValue("ETag")).hasValue("\"1\"");
    assertThat(tokenVersion(colomboStaff)).isGreaterThan(before);
    assertThat(
            send(
                    "PUT",
                    "/api/v1/users/" + colomboStaff,
                    ownerToken,
                    "{\"fullName\":\"Again\",\"roles\":[]}",
                    "\"0\"")
                .statusCode())
        .isEqualTo(412);
  }

  @Test
  void aBranchManagerDoesntRenameSomeoneWhoAlsoWorksElsewhere() throws Exception {
    HttpResponse<String> refused =
        send(
            "PUT",
            "/api/v1/users/" + both,
            leadToken,
            "{\"fullName\":\"Renamed\",\"roles\":[{\"roleId\":\"%s\",\"branchId\":\"%s\"},{\"roleId\":\"%s\",\"branchId\":\"%s\"}]}"
                .formatted(till, colombo, till, kandy),
            "\"0\"");

    assertThat(refused.statusCode()).isEqualTo(403);
  }

  // ---- Turning off, PINs ----------------------------------------------------------------------

  @Test
  void turningSomeoneOffSignsThemOut() throws Exception {
    String theirs = tokenFor(colomboStaff);
    assertThat(send("GET", "/api/v1/permissions", theirs, null, null).statusCode()).isEqualTo(200);

    HttpResponse<String> off =
        send("POST", "/api/v1/users/" + colomboStaff + "/deactivate", leadToken, null, null);

    assertThat(off.statusCode()).as(off.body()).isEqualTo(204);
    assertThat(send("GET", "/api/v1/permissions", theirs, null, null).statusCode()).isEqualTo(401);
    assertThat(
            JSON.readTree(
                    send("GET", "/api/v1/users/" + colomboStaff, ownerToken, null, null).body())
                .get("status")
                .asString())
        .isEqualTo("DEACTIVATED");
    // Again: nothing more to do.
    assertThat(
            send("POST", "/api/v1/users/" + colomboStaff + "/deactivate", ownerToken, null, null)
                .statusCode())
        .isEqualTo(204);
  }

  @Test
  void theLastUserManagerStaysOn() throws Exception {
    HttpResponse<String> refused =
        send("POST", "/api/v1/users/" + owner + "/deactivate", ownerToken, null, null);

    assertThat(refused.statusCode()).isEqualTo(409);
    assertThat(JSON.readTree(refused.body()).get("code").asString()).isEqualTo("AUTH-012");
  }

  @Test
  void aBranchManagerTurnsOffOnlyTheirOwnPeople() throws Exception {
    assertThat(
            send("POST", "/api/v1/users/" + both + "/deactivate", leadToken, null, null)
                .statusCode())
        .isEqualTo(403);
    assertThat(
            send("POST", "/api/v1/users/" + kandyStaff + "/deactivate", leadToken, null, null)
                .statusCode())
        .isEqualTo(404);
  }

  @Test
  void aStaffPinIsSetAndChecked() throws Exception {
    String path = "/api/v1/users/" + colomboStaff + "/pin";

    assertThat(send("PUT", path, leadToken, "{\"pin\":\"4831\"}", null).statusCode())
        .isEqualTo(204);
    assertThat(
            WebIntegrationTest.owner
                .sql("select pin_hash is not null from app_user where id = :u")
                .param("u", colomboStaff)
                .query(Boolean.class)
                .single())
        .isTrue();
    HttpResponse<String> simple = send("PUT", path, leadToken, "{\"pin\":\"1234\"}", null);
    assertThat(simple.statusCode()).isEqualTo(400);
    assertThat(JSON.readTree(simple.body()).get("errors").get(0).get("code").asString())
        .isEqualTo("PIN_TOO_SIMPLE");
    assertThat(
            send("PUT", "/api/v1/users/" + both + "/pin", leadToken, "{\"pin\":\"4831\"}", null)
                .statusCode())
        .isEqualTo(403);
  }

  // ---- Helpers --------------------------------------------------------------------------------

  static String newUser(String name, String email, UUID role, UUID branch) {
    return "{\"fullName\":\"%s\",%s\"roles\":[{\"roleId\":\"%s\",\"branchId\":\"%s\"}]}"
        .formatted(name, email == null ? "" : "\"email\":\"" + email + "\",", role, branch);
  }

  static List<String> names(JsonNode page) {
    List<String> names = new ArrayList<>();
    page.get("items").forEach(user -> names.add(user.get("fullName").asString()));
    return names;
  }

  UUID person(String name, UUID role, UUID branch) {
    UUID user = shop.user(name);
    shop.grant(user, role, branch);
    return user;
  }

  int tokenVersion(UUID user) {
    return WebIntegrationTest.owner
        .sql("select token_version from app_user where id = :id")
        .param("id", user)
        .query(Integer.class)
        .single();
  }

  String tokenFor(UUID user) {
    return tokens
        .issue(
            new AccessTokens.Subject(
                user, shop.tenant(), null, null, List.of(), tokenVersion(user)))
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
