package com.devcity.retailos.devices.internal.service;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.security.KeyFactory;
import java.security.interfaces.ECPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.text.ParseException;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * What a register signs with its private key to get a device token (DEVC-04): a short JWT, ES256,
 * whose {@code iss} is the device's id, {@code tid} its shop, {@code aud} {@value #AUDIENCE},
 * {@code iat} now, {@code exp} at most {@link #MAX_LIFETIME} later, and a fresh {@code jti}.
 *
 * <p>An assertion is used once: its {@code jti} is remembered until it would expire anyway, in this
 * instance's memory. A second instance could take one replayed within those few minutes; the token
 * it gives is the same device's, so the harm is bounded.
 */
@Component
public class DeviceAssertions {

  static final String AUDIENCE = "retailos";
  static final Duration MAX_LIFETIME = Duration.ofMinutes(5);
  static final Duration CLOCK_SKEW = Duration.ofSeconds(30);
  private static final int SWEEP_AT = 10_000;

  private final Map<String, Instant> used = new ConcurrentHashMap<>();

  /** The shop an assertion claims, read before its signature is checked; empty if it has none. */
  public Optional<UUID> claimedShop(String assertion) {
    try {
      Object tid = SignedJWT.parse(assertion).getJWTClaimsSet().getClaim("tid");
      return Optional.of(UUID.fromString(String.valueOf(tid)));
    } catch (ParseException | IllegalArgumentException | NullPointerException e) {
      return Optional.empty();
    }
  }

  /**
   * Whether the assertion was signed by this device's key, for this shop, now, and is new; if so it
   * is now used.
   *
   * @param publicKey the device's key, base64 SubjectPublicKeyInfo as stored
   */
  public boolean accepts(
      String assertion, UUID deviceId, UUID tenantId, String publicKey, Instant now) {
    try {
      SignedJWT jwt = SignedJWT.parse(assertion);
      if (!JWSAlgorithm.ES256.equals(jwt.getHeader().getAlgorithm())
          || !jwt.verify(new ECDSAVerifier(key(publicKey)))) {
        return false;
      }
      JWTClaimsSet claims = jwt.getJWTClaimsSet();
      Instant issued = claims.getIssueTime() == null ? null : claims.getIssueTime().toInstant();
      Instant expires =
          claims.getExpirationTime() == null ? null : claims.getExpirationTime().toInstant();
      boolean holds =
          deviceId.toString().equals(claims.getIssuer())
              && claims.getAudience() != null
              && claims.getAudience().contains(AUDIENCE)
              && tenantId.toString().equals(claims.getClaim("tid"))
              && issued != null
              && expires != null
              && !issued.isAfter(now.plus(CLOCK_SKEW))
              && expires.isAfter(now)
              && !expires.isAfter(issued.plus(MAX_LIFETIME))
              && claims.getJWTID() != null
              && !claims.getJWTID().isBlank();
      return holds && firstUse(deviceId + "/" + claims.getJWTID(), expires, now);
    } catch (ParseException
        | JOSEException
        | java.security.GeneralSecurityException
        | IllegalArgumentException e) {
      return false;
    }
  }

  private boolean firstUse(String key, Instant expires, Instant now) {
    if (used.size() > SWEEP_AT) {
      used.values().removeIf(until -> !until.isAfter(now));
    }
    return used.putIfAbsent(key, expires) == null;
  }

  private static ECPublicKey key(String publicKey) throws java.security.GeneralSecurityException {
    return (ECPublicKey)
        KeyFactory.getInstance("EC")
            .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(publicKey)));
  }
}
