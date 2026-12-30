package com.devcity.retailos.catalog.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.WebIntegrationTest;
import com.devcity.retailos.iam.internal.service.AccessTokens;
import com.devcity.retailos.testdata.TestShop;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** What the catalog's web tests share: people with permissions, and requests as them. */
abstract class CatalogWebTest extends WebIntegrationTest {

  static final JsonMapper JSON = JsonMapper.builder().build();

  @Autowired AccessTokens tokens;

  TestShop shop;
  String manager;
  String pricer;
  String cashier;

  void aShop() {
    shop = TestShop.create(WebIntegrationTest.owner, "Catalog shop " + UUID.randomUUID(), "CMB01");
    manager = tokenFor(person(shop.branch(), "catalog.edit"));
    pricer = tokenFor(person(shop.branch(), "price.edit"));
    cashier = tokenFor(person(null, "sale.create"));
  }

  static List<String> names(JsonNode list) {
    List<String> names = new ArrayList<>();
    list.forEach(item -> names.add(item.get("name").asString()));
    return names;
  }

  static JsonNode json(HttpResponse<String> response, int status) {
    assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
    return response.body().isEmpty() ? null : JSON.readTree(response.body());
  }

  static String fieldCode(JsonNode problem) {
    return problem.get("errors").get(0).get("field").asString()
        + " "
        + problem.get("errors").get(0).get("code").asString();
  }

  List<String> audit(String entity) {
    return WebIntegrationTest.owner
        .sql(
            "select action || ' ' || coalesce(after->>'name', '') from audit_log"
                + " where tenant_id = :t and entity = :e order by seq")
        .param("t", shop.tenant())
        .param("e", entity)
        .query(String.class)
        .list();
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
