package com.devcity.retailos.tax.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.WebIntegrationTest;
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

/** TAXR-01's list, built for the product editor (CATL-03): the shop's rates, not for cashiers. */
class TaxRatesIT extends WebIntegrationTest {

  @Autowired AccessTokens tokens;

  @Test
  void catalogEditorsListTheShopsRatesAndCashiersCant() throws Exception {
    TestShop shop =
        TestShop.create(WebIntegrationTest.owner, "Tax shop " + UUID.randomUUID(), "CMB01");
    shop.taxRate();

    HttpResponse<String> listed = get(token(shop, "catalog.edit"));
    JsonNode rates = JsonMapper.builder().build().readTree(listed.body());

    assertThat(listed.statusCode()).as(listed.body()).isEqualTo(200);
    assertThat(rates).hasSize(1);
    assertThat(rates.get(0).get("name").asString()).isEqualTo("VAT standard");
    assertThat(rates.get(0).get("rate").asString()).isEqualTo("18.0000");
    assertThat(rates.get(0).get("validFrom").asString()).isEqualTo("2024-01-01");
    assertThat(get(token(shop, "sale.create")).statusCode()).isEqualTo(403);
  }

  String token(TestShop shop, String permission) {
    UUID user = shop.user("Person " + UUID.randomUUID());
    shop.grant(user, shop.role("Role " + UUID.randomUUID(), permission), null);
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

  HttpResponse<String> get(String token) throws Exception {
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(
          HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/tax-rates"))
              .header("Authorization", "Bearer " + token)
              .GET()
              .build(),
          HttpResponse.BodyHandlers.ofString());
    }
  }
}
