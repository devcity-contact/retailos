package com.devcity.retailos.iam.internal.service;

import com.devcity.retailos.platform.config.RetailOsProperties;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPrivateKeySpec;
import java.security.spec.ECPublicKeySpec;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import org.bouncycastle.asn1.ASN1Object;
import org.bouncycastle.asn1.sec.SECObjectIdentifiers;
import org.bouncycastle.asn1.x9.X9ECParameters;
import org.bouncycastle.crypto.ec.CustomNamedCurves;
import org.bouncycastle.math.ec.ECPoint;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * The keys that sign access tokens and the keys that verify them (AUTN-03,
 * ../Doc/security.html#tokens): ES256, a P-256 key pair, with a {@code kid} that is the key's RFC
 * 7638 thumbprint. The JWKS ({@code GET /api/v1/.well-known/jwks.json}) publishes the public half
 * of the current key and of the previous one, so a token signed just before a rotation still
 * verifies for its last few minutes.
 *
 * <p>The private keys come from the host's secret store, never from a file in the repository:
 *
 * <ul>
 *   <li>{@code JWT_SIGNING_KEY}: the current key, signs every new token. Required in staging and
 *       production, which stop at start-up without it.
 *   <li>{@code JWT_SIGNING_KEY_PREVIOUS}: the key it replaced, only verified, until the tokens it
 *       signed have expired. Optional.
 * </ul>
 *
 * <p>Each is a P-256 private key as one line of base64 of its PKCS#8 encoding, which {@code openssl
 * genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 | openssl pkcs8 -topk8 -nocrypt -outform
 * DER | openssl base64 -A} makes. The SEC1 encoding ({@code openssl genpkey … -outform DER} alone
 * writes that for an EC key) is read too, so either command works. Rotating every 90 days: make a
 * new one, move the current to {@code JWT_SIGNING_KEY_PREVIOUS}, set the new one as {@code
 * JWT_SIGNING_KEY}, restart. On your computer and in the tests, with no key set, a temporary one is
 * made at start-up: tokens then end when the application stops.
 *
 * <p>ES256 rather than EdDSA, which the docs allow too: Nimbus signs ES256 with the JDK alone, and
 * would need another library (Tink) for EdDSA. Key material is never logged or put in a message.
 */
@Service
public class SigningKeys {

  static final String CURRENT_VARIABLE = "JWT_SIGNING_KEY";
  static final String PREVIOUS_VARIABLE = "JWT_SIGNING_KEY_PREVIOUS";
  static final String MAKE_ONE =
      "openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256"
          + " | openssl pkcs8 -topk8 -nocrypt -outform DER | openssl base64 -A";

  private static final Logger log = LoggerFactory.getLogger(SigningKeys.class);

  private final ECKey current;
  private final ECKey previous;

  public SigningKeys(
      @Value("${retailos.security.token-signing.current-key:}") String currentKey,
      @Value("${retailos.security.token-signing.previous-key:}") String previousKey,
      RetailOsProperties properties) {
    if (currentKey.isBlank()) {
      if (properties.environment().isShared()) {
        throw new IllegalStateException(
            CURRENT_VARIABLE + " is not set. Make a key with: " + MAKE_ONE);
      }
      this.current = temporaryKey();
      log.warn(
          "No {} set: signing with a temporary key, so access tokens end when the application"
              + " stops. Fine on your computer and in tests only.",
          CURRENT_VARIABLE);
    } else {
      this.current = fromPkcs8(currentKey, CURRENT_VARIABLE);
    }
    this.previous =
        previousKey.isBlank() ? null : fromPkcs8(previousKey, PREVIOUS_VARIABLE).toPublicJWK();
    if (previous != null && previous.getKeyID().equals(current.getKeyID())) {
      throw new IllegalStateException(
          PREVIOUS_VARIABLE
              + " is the same key as "
              + CURRENT_VARIABLE
              + ": set a new current key");
    }
    log.info(
        "Signing access tokens with key {}{}",
        current.getKeyID(),
        previous == null ? "" : "; still verifying key " + previous.getKeyID());
  }

  /** The current key, with its private half, for signing a new token (AUTN-04). */
  public ECKey signingKey() {
    return current;
  }

  /** The public halves of the current key and, if there is one, the previous one: the JWKS. */
  public JWKSet publicKeys() {
    List<com.nimbusds.jose.jwk.JWK> keys = new ArrayList<>();
    keys.add(current.toPublicJWK());
    if (previous != null) {
      keys.add(previous);
    }
    return new JWKSet(keys);
  }

  static ECKey temporaryKey() {
    try {
      return new ECKeyGenerator(Curve.P_256)
          .keyUse(KeyUse.SIGNATURE)
          .algorithm(JWSAlgorithm.ES256)
          .keyIDFromThumbprint(true)
          .generate();
    } catch (JOSEException e) {
      throw new IllegalStateException("Can't make a temporary signing key", e);
    }
  }

  /**
   * Reads a P-256 private key from one line of base64, PKCS#8 or SEC1, and works out its public
   * half: the secret store holds a single value, and the public key follows from the private one (Q
   * = d·G).
   */
  static ECKey fromPkcs8(String base64, String variable) {
    try {
      byte[] der = Base64.getMimeDecoder().decode(base64.strip());
      KeyFactory ec = KeyFactory.getInstance("EC");
      ECPrivateKey privateKey = privateKey(ec, der, variable);
      if (!Curve.P_256.equals(Curve.forECParameterSpec(privateKey.getParams()))) {
        throw new IllegalStateException(
            variable + " is not a P-256 key. Make one with: " + MAKE_ONE);
      }
      X9ECParameters p256 = CustomNamedCurves.getByName("secp256r1");
      ECPoint q = p256.getG().multiply(privateKey.getS()).normalize();
      ECPublicKey publicKey =
          (ECPublicKey)
              ec.generatePublic(
                  new ECPublicKeySpec(
                      new java.security.spec.ECPoint(
                          q.getAffineXCoord().toBigInteger(), q.getAffineYCoord().toBigInteger()),
                      privateKey.getParams()));
      return new ECKey.Builder(Curve.P_256, publicKey)
          .privateKey(privateKey)
          .keyUse(KeyUse.SIGNATURE)
          .algorithm(JWSAlgorithm.ES256)
          .keyIDFromThumbprint()
          .build();
    } catch (IllegalArgumentException | ClassCastException | GeneralSecurityException e) {
      // The cause is left out on purpose: it could quote part of the key.
      throw new IllegalStateException(
          variable
              + " is not a P-256 private key as one line of base64 PKCS#8. Make one with: "
              + MAKE_ONE);
    } catch (JOSEException e) {
      throw new IllegalStateException("Can't work out the key id of " + variable);
    }
  }

  /** PKCS#8 first; if it isn't, SEC1 (RFC 5915), naming P-256 or no curve at all. */
  private static ECPrivateKey privateKey(KeyFactory ec, byte[] der, String variable)
      throws GeneralSecurityException {
    try {
      return (ECPrivateKey) ec.generatePrivate(new PKCS8EncodedKeySpec(der));
    } catch (InvalidKeySpecException notPkcs8) {
      org.bouncycastle.asn1.sec.ECPrivateKey sec1 =
          org.bouncycastle.asn1.sec.ECPrivateKey.getInstance(der);
      ASN1Object curve = sec1.getParametersObject();
      if (curve != null && !SECObjectIdentifiers.secp256r1.equals(curve)) {
        throw new IllegalStateException(
            variable + " is not a P-256 key. Make one with: " + MAKE_ONE);
      }
      AlgorithmParameters parameters = AlgorithmParameters.getInstance("EC");
      parameters.init(new ECGenParameterSpec("secp256r1"));
      return (ECPrivateKey)
          ec.generatePrivate(
              new ECPrivateKeySpec(
                  sec1.getKey(), parameters.getParameterSpec(ECParameterSpec.class)));
    }
  }
}
