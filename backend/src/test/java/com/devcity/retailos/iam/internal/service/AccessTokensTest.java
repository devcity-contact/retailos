package com.devcity.retailos.iam.internal.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.platform.config.EnvironmentName;
import com.devcity.retailos.platform.time.BusinessCalendar;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jwt.SignedJWT;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * AUTN-04: an access token is an ES256 JWT with the current key's kid, the documented claims (sub,
 * tid, bid, did, roles, ver) plus iss, iat, exp and jti, lives 10 minutes, verifies with the
 * published key, and stops verifying when changed.
 */
class AccessTokensTest {

  static final Instant NOW = Instant.parse("2026-12-14T04:30:00Z");

  final SigningKeys keys = new SigningKeys("", "", SigningKeysTest.in(EnvironmentName.TEST));
  final AccessTokens tokens =
      new AccessTokens(
          keys,
          new BusinessCalendar(Clock.fixed(NOW, ZoneOffset.UTC), ZoneId.of("Asia/Colombo")),
          Duration.ofMinutes(10));

  final UUID user = UUID.randomUUID();
  final UUID shop = UUID.randomUUID();
  final UUID branch = UUID.randomUUID();
  final UUID role = UUID.randomUUID();

  @Test
  void carriesTheDocumentedClaimsForTenMinutes() throws Exception {
    AccessTokens.IssuedToken issued =
        tokens.issue(new AccessTokens.Subject(user, shop, branch, null, List.of(role), 3));

    SignedJWT jwt = SignedJWT.parse(issued.value());
    var claims = jwt.getJWTClaimsSet();
    assertThat(jwt.getHeader().getAlgorithm()).isEqualTo(JWSAlgorithm.ES256);
    assertThat(jwt.getHeader().getKeyID()).isEqualTo(keys.signingKey().getKeyID());
    assertThat(claims.getSubject()).isEqualTo(user.toString());
    assertThat(claims.getStringClaim("tid")).isEqualTo(shop.toString());
    assertThat(claims.getStringClaim("bid")).isEqualTo(branch.toString());
    assertThat(claims.getClaim("did")).as("no device").isNull();
    assertThat(claims.getStringListClaim("roles")).containsExactly(role.toString());
    assertThat(claims.getIntegerClaim("ver")).isEqualTo(3);
    assertThat(claims.getIssuer()).isEqualTo(AccessTokens.ISSUER);
    assertThat(claims.getJWTID()).isNotBlank();
    assertThat(claims.getIssueTime().toInstant()).isEqualTo(NOW);
    assertThat(claims.getExpirationTime().toInstant()).isEqualTo(NOW.plusSeconds(600));
    assertThat(issued.expiresAt()).isEqualTo(NOW.plusSeconds(600));
  }

  @Test
  void verifiesWithThePublishedKeyAndNotOnceChanged() throws Exception {
    String token =
        tokens.issue(new AccessTokens.Subject(user, shop, null, null, List.of(), 0)).value();
    ECDSAVerifier published =
        new ECDSAVerifier(keys.publicKeys().getKeyByKeyId(keys.signingKey().getKeyID()).toECKey());

    assertThat(SignedJWT.parse(token).verify(published)).isTrue();
    String[] parts = token.split("\\.");
    String otherShop =
        java.util.Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(
                new String(java.util.Base64.getUrlDecoder().decode(parts[1]))
                    .replace(shop.toString(), UUID.randomUUID().toString())
                    .getBytes());
    assertThat(SignedJWT.parse(parts[0] + "." + otherShop + "." + parts[2]).verify(published))
        .isFalse();
  }
}
