package com.devcity.retailos.iam.internal.web;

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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * AUTN-12, over HTTP with the application logged in as {@code retailos_app}: an access token stops
 * working as soon as the person's roles change or they are turned off, with 401 and {@code
 * invalid_token}, so the app refreshes. Versions aren't kept here (cache-for 0s), so each change
 * shows on the next request.
 */
@TestPropertySource(properties = "retailos.security.token-versions.cache-for=0s")
class TokenVersionIT extends WebIntegrationTest {

  /** A stand-in for any endpoint that needs a signed-in user. */
  @TestConfiguration
  static class Probe {

    @RestController
    static class Ping {
      @GetMapping("/api/v1/test-version")
      String ping() {
        return "\"ok\"";
      }
    }
  }

  @Autowired AccessTokens tokens;

  TestShop shop;
  UUID nimal;
  UUID manager;

  @BeforeEach
  void aShop() {
    shop = TestShop.create(owner, "Version shop " + UUID.randomUUID(), "CMB01");
    manager = shop.role("Manager", "sale.discount.override");
    nimal = shop.user("Nimal Perera");
    shop.grant(nimal, manager, null);
  }

  /** A token for Nimal with his version as it is now. */
  String token() {
    int version =
        owner
            .sql("select token_version from app_user where id = :id")
            .param("id", nimal)
            .query(Integer.class)
            .single();
    return tokens
        .issue(
            new AccessTokens.Subject(nimal, shop.tenant(), null, null, List.of(manager), version))
        .value();
  }

  @Test
  void aTokenWithThePersonsVersionWorks() throws Exception {
    assertThat(ping(token()).statusCode()).isEqualTo(200);
  }

  @Test
  void aRoleChangeEndsTheTokensIssuedBefore() throws Exception {
    String before = token();
    owner
        .sql(
            "insert into user_role (tenant_id, user_id, role_id, branch_id) values (:t, :u, :r,"
                + " :b)")
        .param("t", shop.tenant())
        .param("u", nimal)
        .param("r", shop.role("Cashier", "sale.create"))
        .param("b", shop.branch())
        .update();

    HttpResponse<String> refused = ping(before);

    assertThat(refused.statusCode()).isEqualTo(401);
    assertThat(refused.headers().firstValue("WWW-Authenticate"))
        .hasValue("Bearer error=\"invalid_token\"");
    assertThat(ping(token()).statusCode()).as("a token with the new version").isEqualTo(200);
  }

  @Test
  void turningSomeoneOffEndsTheirTokens() throws Exception {
    String before = token();
    owner.sql("update app_user set active = false where id = :id").param("id", nimal).update();

    assertThat(ping(before).statusCode()).isEqualTo(401);
    assertThat(ping(token()).statusCode()).as("even with the new version").isEqualTo(401);
  }

  HttpResponse<String> ping(String token) throws Exception {
    HttpRequest request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/test-version"))
            .header("Accept", "application/json")
            .header("Authorization", "Bearer " + token)
            .build();
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
  }
}
