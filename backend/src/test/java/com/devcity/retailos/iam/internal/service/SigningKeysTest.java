package com.devcity.retailos.iam.internal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devcity.retailos.platform.config.EnvironmentName;
import com.devcity.retailos.platform.config.RetailOsProperties;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSObject;
import com.nimbusds.jose.Payload;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWK;
import java.math.BigInteger;
import java.net.URI;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.time.ZoneId;
import java.util.Base64;
import java.util.List;
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo;
import org.bouncycastle.asn1.sec.SECObjectIdentifiers;
import org.junit.jupiter.api.Test;

/**
 * AUTN-03: the signing keys come from JWT_SIGNING_KEY and JWT_SIGNING_KEY_PREVIOUS as base64 PKCS#8
 * P-256 private keys, with the public half worked out and the RFC 7638 thumbprint as {@code kid};
 * the JWKS publishes the current then the previous key, public halves only; staging and production
 * refuse to start without a key, while local and test make a temporary one; a token signed with the
 * current key verifies with the published one; and nothing about a bad key ends up in a message.
 */
class SigningKeysTest {

  static RetailOsProperties in(EnvironmentName environment) {
    return new RetailOsProperties(
        environment,
        ZoneId.of("Asia/Colombo"),
        new RetailOsProperties.Web(List.of(URI.create("https://admin.example.lk"))));
  }

  /** A new P-256 key pair from the JDK, as openssl genpkey would make it. */
  static KeyPair p256() throws Exception {
    KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
    generator.initialize(new ECGenParameterSpec("secp256r1"));
    return generator.generateKeyPair();
  }

  static String pkcs8(KeyPair pair) {
    return Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded());
  }

  @Test
  void readsTheKeyAndWorksOutItsPublicHalf() throws Exception {
    KeyPair pair = p256();

    ECKey key = new SigningKeys(pkcs8(pair), "", in(EnvironmentName.PROD)).signingKey();

    assertThat(key.toECPublicKey().getW())
        .isEqualTo(((java.security.interfaces.ECPublicKey) pair.getPublic()).getW());
    assertThat(key.isPrivate()).isTrue();
    assertThat(key.getAlgorithm()).isEqualTo(JWSAlgorithm.ES256);
    assertThat(key.getKeyID()).isEqualTo(key.computeThumbprint().toString());
  }

  /**
   * SEC1, as {@code openssl genpkey -outform DER} writes an EC key: the documented command converts
   * to PKCS#8, but a key made without that step works too, naming P-256 or no curve.
   */
  @Test
  void alsoReadsTheSec1FormWithOrWithoutTheCurve() throws Exception {
    KeyPair pair = p256();
    BigInteger d = ((java.security.interfaces.ECPrivateKey) pair.getPrivate()).getS();
    String withCurve =
        Base64.getEncoder()
            .encodeToString(
                new org.bouncycastle.asn1.sec.ECPrivateKey(256, d, SECObjectIdentifiers.secp256r1)
                    .getEncoded());
    String withoutCurve =
        Base64.getEncoder()
            .encodeToString(
                PrivateKeyInfo.getInstance(pair.getPrivate().getEncoded())
                    .parsePrivateKey()
                    .toASN1Primitive()
                    .getEncoded());
    java.security.spec.ECPoint expected =
        ((java.security.interfaces.ECPublicKey) pair.getPublic()).getW();

    for (String sec1 : List.of(withCurve, withoutCurve)) {
      ECKey key = new SigningKeys(sec1, "", in(EnvironmentName.PROD)).signingKey();
      assertThat(key.toECPublicKey().getW()).isEqualTo(expected);
    }
  }

  @Test
  void aSec1KeyOnAnotherCurveIsRefused() throws Exception {
    KeyPairGenerator p384 = KeyPairGenerator.getInstance("EC");
    p384.initialize(new ECGenParameterSpec("secp384r1"));
    BigInteger d =
        ((java.security.interfaces.ECPrivateKey) p384.generateKeyPair().getPrivate()).getS();
    String sec1 =
        Base64.getEncoder()
            .encodeToString(
                new org.bouncycastle.asn1.sec.ECPrivateKey(384, d, SECObjectIdentifiers.secp384r1)
                    .getEncoded());

    assertThatThrownBy(() -> new SigningKeys(sec1, "", in(EnvironmentName.PROD)))
        .hasMessageContaining("JWT_SIGNING_KEY is not a P-256 key")
        .hasNoCause();
  }

  @Test
  void theJwksHasTheCurrentThenThePreviousKeyAndNoPrivateHalves() throws Exception {
    SigningKeys keys = new SigningKeys(pkcs8(p256()), pkcs8(p256()), in(EnvironmentName.PROD));

    List<JWK> published = keys.publicKeys().getKeys();

    assertThat(published).hasSize(2);
    assertThat(published.getFirst().getKeyID()).isEqualTo(keys.signingKey().getKeyID());
    assertThat(published).noneMatch(JWK::isPrivate);
    assertThat(keys.publicKeys().toString()).doesNotContain("\"d\"");
  }

  @Test
  void aTokenSignedWithTheCurrentKeyVerifiesWithThePublishedOne() throws Exception {
    SigningKeys keys = new SigningKeys(pkcs8(p256()), "", in(EnvironmentName.STAGING));
    JWSObject token =
        new JWSObject(
            new JWSHeader.Builder(JWSAlgorithm.ES256).keyID(keys.signingKey().getKeyID()).build(),
            new Payload("{\"sub\":\"demo\"}"));
    token.sign(new ECDSASigner(keys.signingKey()));

    ECKey published = keys.publicKeys().getKeyByKeyId(token.getHeader().getKeyID()).toECKey();

    assertThat(JWSObject.parse(token.serialize()).verify(new ECDSAVerifier(published))).isTrue();
  }

  @Test
  void stagingAndProductionRefuseToStartWithoutAKey() {
    for (EnvironmentName shared : List.of(EnvironmentName.STAGING, EnvironmentName.PROD)) {
      assertThatThrownBy(() -> new SigningKeys("", "", in(shared)))
          .as(shared.name())
          .isInstanceOf(IllegalStateException.class)
          .hasMessageContaining("JWT_SIGNING_KEY is not set")
          .hasMessageContaining("openssl genpkey");
    }
  }

  @Test
  void localAndTestMakeATemporaryKey() {
    for (EnvironmentName own : List.of(EnvironmentName.LOCAL, EnvironmentName.TEST)) {
      SigningKeys keys = new SigningKeys("", "", in(own));

      assertThat(keys.signingKey().isPrivate()).as(own.name()).isTrue();
      assertThat(keys.publicKeys().getKeys()).hasSize(1);
    }
    assertThat(new SigningKeys("", "", in(EnvironmentName.LOCAL)).signingKey().getKeyID())
        .as("a new one each start")
        .isNotEqualTo(new SigningKeys("", "", in(EnvironmentName.LOCAL)).signingKey().getKeyID());
  }

  @Test
  void aBadKeyIsRefusedWithoutQuotingIt() throws Exception {
    KeyPairGenerator p384 = KeyPairGenerator.getInstance("EC");
    p384.initialize(new ECGenParameterSpec("secp384r1"));
    String otherCurve = pkcs8(p384.generateKeyPair());
    String garbage = "c2VjcmV0LWJ1dC1ub3QtYS1rZXk=";

    assertThatThrownBy(() -> new SigningKeys(otherCurve, "", in(EnvironmentName.PROD)))
        .hasMessageContaining("JWT_SIGNING_KEY is not a P-256 key")
        .hasNoCause();
    assertThatThrownBy(() -> new SigningKeys(garbage, "", in(EnvironmentName.PROD)))
        .hasMessageContaining("JWT_SIGNING_KEY is not a P-256 private key")
        .hasMessageNotContaining(garbage)
        .hasNoCause();
    assertThatThrownBy(() -> new SigningKeys(pkcs8(p256()), garbage, in(EnvironmentName.PROD)))
        .hasMessageContaining("JWT_SIGNING_KEY_PREVIOUS is not a P-256 private key");
  }

  @Test
  void thePreviousKeyCannotBeTheCurrentOne() throws Exception {
    String same = pkcs8(p256());

    assertThatThrownBy(() -> new SigningKeys(same, same, in(EnvironmentName.PROD)))
        .hasMessageContaining("JWT_SIGNING_KEY_PREVIOUS is the same key as JWT_SIGNING_KEY");
  }
}
