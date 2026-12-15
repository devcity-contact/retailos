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
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * AUTZ-01: {@code GET /api/v1/permissions} gives every permission by its key, with its area and its
 * description in the caller's language, to anyone signed in.
 */
class PermissionsIT extends WebIntegrationTest {

  static final JsonMapper JSON = JsonMapper.builder().build();

  @Autowired AccessTokens tokens;

  String token() {
    TestShop shop = TestShop.create(owner, "Permissions shop " + UUID.randomUUID(), "CMB01");
    UUID kumari = shop.user("Kumari Silva");
    return tokens
        .issue(new AccessTokens.Subject(kumari, shop.tenant(), null, null, List.of(), 0))
        .value();
  }

  @Test
  void everyPermissionWithItsAreaAndDescription() throws Exception {
    HttpResponse<String> response = get(token(), "si");

    assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    JsonNode list = JSON.readTree(response.body());
    assertThat(list).hasSize(Permission.values().length);
    JsonNode first = list.get(0);
    assertThat(first.get("key").asString()).isEqualTo("sale.create");
    assertThat(first.get("area").asString()).isEqualTo("SALES");
    assertThat(first.get("description").asString()).isEqualTo("ටිල් එකේ විකුණුම් කරන්න");
  }

  @Test
  void onlyForSomeoneSignedIn() throws Exception {
    assertThat(get(null, "en").statusCode()).isEqualTo(401);
  }

  HttpResponse<String> get(String token, String language) throws Exception {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/permissions"))
            .header("Accept", "application/json")
            .header("Accept-Language", language);
    if (token != null) {
      request.header("Authorization", "Bearer " + token);
    }
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
  }
}
