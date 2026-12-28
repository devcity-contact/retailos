package com.devcity.retailos.iam.internal.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devcity.retailos.iam.internal.service.AccessTokens;
import com.devcity.retailos.iam.internal.service.SigningKeys;
import com.devcity.retailos.platform.config.EnvironmentName;
import com.devcity.retailos.platform.config.RetailOsProperties;
import com.devcity.retailos.platform.time.BusinessCalendar;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;

/**
 * AUTN-05: the decoder accepts only this application's access tokens (its keys, ES256, issuer
 * retailos, not expired, unchanged), and a token's claims become the {@link SignedInUser}; a token
 * whose claims are not as issued is refused.
 */
class TokenCheckTest {

  static final RetailOsProperties TEST =
      new RetailOsProperties(
          EnvironmentName.TEST,
          ZoneId.of("Asia/Colombo"),
          new RetailOsProperties.Web(List.of(URI.create("https://admin.example.lk"))));

  final SigningKeys keys = new SigningKeys("", "", TEST);
  final JwtDecoder decoder = new ApiSecurityConfiguration().jwtDecoder(keys);

  final UUID user = UUID.randomUUID();
  final UUID shop = UUID.randomUUID();
  final UUID branch = UUID.randomUUID();
  final UUID role = UUID.randomUUID();

  String tokenAt(SigningKeys signer, Instant now) {
    return new AccessTokens(
            signer,
            new BusinessCalendar(Clock.fixed(now, ZoneOffset.UTC), ZoneId.of("Asia/Colombo")),
            Duration.ofMinutes(10))
        .issue(new AccessTokens.Subject(user, shop, branch, null, List.of(role), 4))
        .value();
  }

  @Test
  void aValidTokenBecomesTheSignedInUser() {
    Jwt jwt = decoder.decode(tokenAt(keys, Instant.now()));

    SignedInUser signedIn = (SignedInUser) ApiSecurityConfiguration.signedIn(jwt).getPrincipal();

    assertThat(signedIn.userId()).isEqualTo(user);
    assertThat(signedIn.tenantId()).isEqualTo(shop);
    assertThat(signedIn.branchId()).isEqualTo(branch);
    assertThat(signedIn.deviceId()).isNull();
    assertThat(signedIn.roleIds()).containsExactly(role);
    assertThat(signedIn.tokenVersion()).isEqualTo(4);
    assertThat(signedIn.tokenId()).isEqualTo(jwt.getId());
  }

  @Test
  void aSignInsTokenNamesItsSessionAndOthersNone() {
    UUID session = UUID.randomUUID();
    AccessTokens issuer =
        new AccessTokens(
            keys,
            new BusinessCalendar(Clock.systemUTC(), ZoneId.of("Asia/Colombo")),
            Duration.ofMinutes(10));
    String fromSignIn =
        issuer
            .issue(
                new AccessTokens.Subject(user, shop, null, null, List.of(role), 4, false, session))
            .value();

    SignedInUser signedIn =
        (SignedInUser) ApiSecurityConfiguration.signedIn(decoder.decode(fromSignIn)).getPrincipal();
    SignedInUser other =
        (SignedInUser)
            ApiSecurityConfiguration.signedIn(decoder.decode(tokenAt(keys, Instant.now())))
                .getPrincipal();

    assertThat(decoder.decode(fromSignIn).getClaimAsString("sid")).isEqualTo(session.toString());
    assertThat(signedIn.sessionId()).isEqualTo(session);
    assertThat(other.sessionId()).isNull();
  }

  @Test
  void aRegistersOwnTokenIsNamedByItsDevice() {
    UUID device = UUID.randomUUID();
    String token =
        new AccessTokens(
                keys,
                new BusinessCalendar(Clock.systemUTC(), ZoneId.of("Asia/Colombo")),
                Duration.ofMinutes(10))
            .issueForDevice(shop, branch, device)
            .value();

    var authentication = ApiSecurityConfiguration.signedIn(decoder.decode(token));

    SignedInUser register = (SignedInUser) authentication.getPrincipal();
    assertThat(register.deviceOnly()).isTrue();
    assertThat(register.deviceId()).isEqualTo(device);
    assertThat(register.branchId()).isEqualTo(branch);
    assertThat(authentication.getName()).isEqualTo("device:" + device);
  }

  @Test
  void anExpiredTokenIsRefused() {
    String expired = tokenAt(keys, Instant.now().minus(Duration.ofHours(1)));

    assertThatThrownBy(() -> decoder.decode(expired)).isInstanceOf(JwtException.class);
  }

  @Test
  void aTokenSignedWithAnotherKeyIsRefused() {
    String foreign = tokenAt(new SigningKeys("", "", TEST), Instant.now());

    assertThatThrownBy(() -> decoder.decode(foreign)).isInstanceOf(JwtException.class);
  }

  @Test
  void aChangedTokenIsRefused() {
    String[] parts = tokenAt(keys, Instant.now()).split("\\.");
    String payload =
        new String(java.util.Base64.getUrlDecoder().decode(parts[1]))
            .replace(shop.toString(), UUID.randomUUID().toString());
    String changed =
        parts[0]
            + "."
            + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes())
            + "."
            + parts[2];

    assertThatThrownBy(() -> decoder.decode(changed)).isInstanceOf(JwtException.class);
  }

  @Test
  void aTokenFromAnotherIssuerIsRefused() throws Exception {
    SignedJWT other =
        new SignedJWT(
            new JWSHeader.Builder(JWSAlgorithm.ES256).keyID(keys.signingKey().getKeyID()).build(),
            claims().issuer("someone-else").build());
    other.sign(new ECDSASigner(keys.signingKey()));

    assertThatThrownBy(() -> decoder.decode(other.serialize())).isInstanceOf(JwtException.class);
  }

  @Test
  void onlyEs256IsAccepted() throws Exception {
    SignedJWT hs256 =
        new SignedJWT(
            new JWSHeader(JWSAlgorithm.HS256), claims().issuer(AccessTokens.ISSUER).build());
    hs256.sign(new MACSigner(new byte[32]));

    assertThatThrownBy(() -> decoder.decode(hs256.serialize())).isInstanceOf(JwtException.class);
  }

  @Test
  void aTokenWithoutItsClaimsIsRefused() throws Exception {
    SignedJWT noShop =
        new SignedJWT(
            new JWSHeader.Builder(JWSAlgorithm.ES256).keyID(keys.signingKey().getKeyID()).build(),
            new JWTClaimsSet.Builder()
                .issuer(AccessTokens.ISSUER)
                .subject(user.toString())
                .issueTime(new Date())
                .expirationTime(Date.from(Instant.now().plusSeconds(600)))
                .claim("ver", 0)
                .build());
    noShop.sign(new ECDSASigner(keys.signingKey()));
    Jwt jwt = decoder.decode(noShop.serialize());

    assertThatThrownBy(() -> ApiSecurityConfiguration.signedIn(jwt))
        .isInstanceOf(InvalidBearerTokenException.class);
  }

  JWTClaimsSet.Builder claims() {
    return new JWTClaimsSet.Builder()
        .subject(user.toString())
        .issueTime(new Date())
        .expirationTime(Date.from(Instant.now().plusSeconds(600)))
        .claim("tid", shop.toString())
        .claim("roles", List.of())
        .claim("ver", 0);
  }
}
