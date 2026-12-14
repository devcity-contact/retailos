package com.devcity.retailos.iam.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.iam.internal.service.SigningKeys;
import com.devcity.retailos.platform.config.EnvironmentName;
import com.devcity.retailos.platform.config.RetailOsProperties;
import java.net.URI;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

/**
 * AUTN-03: {@code GET /api/v1/.well-known/jwks.json} answers with the public halves of the signing
 * keys as a JSON Web Key Set, ES256 on P-256, and lets caches keep it for 5 minutes.
 */
class JwksControllerTest {

  final SigningKeys keys =
      new SigningKeys(
          "",
          "",
          new RetailOsProperties(
              EnvironmentName.TEST,
              ZoneId.of("Asia/Colombo"),
              new RetailOsProperties.Web(List.of(URI.create("https://admin.example.lk")))));

  @Test
  void publishesThePublicKeyAsAJsonWebKeySet() {
    ResponseEntity<JwksController.JwkSetView> response = new JwksController(keys).jwks();

    assertThat(response.getStatusCode().value()).isEqualTo(200);
    assertThat(response.getBody().keys())
        .singleElement()
        .satisfies(key -> {
          assertThat(key.kty()).isEqualTo("EC");
          assertThat(key.crv()).isEqualTo("P-256");
          assertThat(key.alg()).isEqualTo("ES256");
          assertThat(key.use()).isEqualTo("sig");
          assertThat(key.kid()).isEqualTo(keys.signingKey().getKeyID());
          assertThat(key.x()).isEqualTo(keys.signingKey().getX().toString());
          assertThat(key.y()).isEqualTo(keys.signingKey().getY().toString());
        });
  }

  @Test
  void cachesMayKeepItForFiveMinutes() {
    assertThat(new JwksController(keys).jwks().getHeaders().getCacheControl())
        .isEqualTo("max-age=300, public");
  }
}
