package com.devcity.retailos.devices.internal.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.ECPrivateKey;
import java.security.spec.ECGenParameterSpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;

/** DEVC-04: what a register signs with its key to get a device token, and what it may not. */
class DeviceAssertionsTest {

  static final Instant NOW = Instant.parse("2026-12-17T09:00:00Z");

  final DeviceAssertions assertions = new DeviceAssertions();
  final UUID device = UUID.randomUUID();
  final UUID shop = UUID.randomUUID();
  final KeyPair keys = keys();
  final String publicKey = Base64.getEncoder().encodeToString(keys.getPublic().getEncoded());

  static KeyPair keys() {
    try {
      KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
      generator.initialize(new ECGenParameterSpec("secp256r1"));
      return generator.generateKeyPair();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  String signed(KeyPair with, UnaryOperator<JWTClaimsSet.Builder> change) throws Exception {
    JWTClaimsSet.Builder claims =
        new JWTClaimsSet.Builder()
            .issuer(device.toString())
            .audience("retailos")
            .claim("tid", shop.toString())
            .issueTime(Date.from(NOW))
            .expirationTime(Date.from(NOW.plusSeconds(60)))
            .jwtID(UUID.randomUUID().toString());
    SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.ES256), change.apply(claims).build());
    jwt.sign(new ECDSASigner((ECPrivateKey) with.getPrivate()));
    return jwt.serialize();
  }

  boolean accepts(String assertion) {
    return assertions.accepts(assertion, device, shop, publicKey, NOW);
  }

  @Test
  void aFreshAssertionSignedWithTheDevicesKeyIsAcceptedOnce() throws Exception {
    String assertion = signed(keys, c -> c);

    assertThat(assertions.claimedShop(assertion)).hasValue(shop);
    assertThat(accepts(assertion)).isTrue();
    assertThat(accepts(assertion)).as("the same one again").isFalse();
  }

  @Test
  void anotherKeyOrOtherClaimsAreRefused() throws Exception {
    assertThat(accepts(signed(keys(), c -> c))).as("another key").isFalse();
    assertThat(accepts(signed(keys, c -> c.issuer(UUID.randomUUID().toString()))))
        .as("another device")
        .isFalse();
    assertThat(accepts(signed(keys, c -> c.claim("tid", UUID.randomUUID().toString()))))
        .as("another shop")
        .isFalse();
    assertThat(accepts(signed(keys, c -> c.audience("someone-else")))).as("audience").isFalse();
    assertThat(accepts(signed(keys, c -> c.jwtID(null)))).as("no jti").isFalse();
  }

  @Test
  void itMustBeCurrentAndShortLived() throws Exception {
    assertThat(accepts(signed(keys, c -> c.expirationTime(Date.from(NOW.minusSeconds(1))))))
        .as("expired")
        .isFalse();
    assertThat(
            accepts(
                signed(keys, c -> c.expirationTime(Date.from(NOW.plus(Duration.ofMinutes(10)))))))
        .as("longer than 5 minutes")
        .isFalse();
    assertThat(
            accepts(
                signed(
                    keys,
                    c ->
                        c.issueTime(Date.from(NOW.plusSeconds(120)))
                            .expirationTime(Date.from(NOW.plusSeconds(180))))))
        .as("issued in the future")
        .isFalse();
  }

  @Test
  void notAJwtIsNothing() {
    assertThat(assertions.claimedShop("hello")).isEmpty();
    assertThat(accepts("hello")).isFalse();
  }
}
