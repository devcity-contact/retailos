package com.devcity.retailos.iam.internal.service;

import com.devcity.retailos.platform.id.Ids;
import com.devcity.retailos.platform.time.BusinessCalendar;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Issues access tokens (AUTN-04, ../Doc/security.html#tokens): ES256 JWTs signed with the current
 * key of {@link SigningKeys}, 10 minutes by default ({@code
 * retailos.security.access-token.lifetime}).
 *
 * <p>Claims: {@code sub} the user, {@code tid} the shop, {@code bid} the branch and {@code did} the
 * device when there is one, {@code roles} the user's role ids (stable, unlike names a shop can
 * edit), {@code ver} the user's token version (AUTN-12), plus {@code iss}, {@code iat}, {@code exp}
 * and a {@code jti} for logs and audit. The resource server (AUTN-05) verifies them against the
 * JWKS. Kept in memory by the apps, never in localStorage.
 */
@Service
public class AccessTokens {

  public static final String ISSUER = "retailos";

  private final SigningKeys keys;
  private final BusinessCalendar calendar;
  private final Duration lifetime;

  public AccessTokens(
      SigningKeys keys,
      BusinessCalendar calendar,
      @Value("${retailos.security.access-token.lifetime:PT10M}") Duration lifetime) {
    this.keys = keys;
    this.calendar = calendar;
    this.lifetime = lifetime;
  }

  /** The claim that limits a token to one purpose; absent on an ordinary token. */
  public static final String SCOPE_CLAIM = "scp";

  /** {@link #SCOPE_CLAIM}'s value on a token that only sets up two-step sign-in (AUTN-08). */
  public static final String TWO_STEP_SETUP_SCOPE = "two-step-setup";

  /**
   * The {@code scp} of a register's own token (DEVC-04): its shop, branch and device, no person
   * ({@code sub}, {@code roles} and {@code ver} are left out).
   */
  public static final String DEVICE_SCOPE = "device";

  /** Signs a new access token for the user. */
  public IssuedToken issue(Subject subject) {
    Instant now = calendar.now();
    Instant expiresAt = now.plus(lifetime);
    JWTClaimsSet.Builder claims =
        new JWTClaimsSet.Builder()
            .issuer(ISSUER)
            .subject(subject.userId().toString())
            .jwtID(Ids.newId().toString())
            .issueTime(Date.from(now))
            .expirationTime(Date.from(expiresAt))
            .claim("tid", subject.tenantId().toString())
            .claim("roles", subject.roleIds().stream().map(UUID::toString).toList())
            .claim("ver", subject.tokenVersion());
    if (subject.branchId() != null) {
      claims.claim("bid", subject.branchId().toString());
    }
    if (subject.deviceId() != null) {
      claims.claim("did", subject.deviceId().toString());
    }
    if (subject.twoStepSetupOnly()) {
      claims.claim(SCOPE_CLAIM, TWO_STEP_SETUP_SCOPE);
    }
    if (subject.sessionId() != null) {
      claims.claim("sid", subject.sessionId().toString());
    }
    SignedJWT jwt =
        new SignedJWT(
            new JWSHeader.Builder(JWSAlgorithm.ES256)
                .keyID(keys.signingKey().getKeyID())
                .type(JOSEObjectType.JWT)
                .build(),
            claims.build());
    try {
      jwt.sign(new ECDSASigner(keys.signingKey()));
    } catch (JOSEException e) {
      throw new IllegalStateException("Can't sign an access token", e);
    }
    return new IssuedToken(jwt.serialize(), expiresAt);
  }

  /** A register's own token (DEVC-04): no person, only where it is and which device it is. */
  public IssuedToken issueForDevice(UUID tenantId, UUID branchId, UUID deviceId) {
    Objects.requireNonNull(tenantId, "tenantId");
    Objects.requireNonNull(branchId, "branchId");
    Objects.requireNonNull(deviceId, "deviceId");
    Instant now = calendar.now();
    Instant expiresAt = now.plus(lifetime);
    JWTClaimsSet claims =
        new JWTClaimsSet.Builder()
            .issuer(ISSUER)
            .jwtID(Ids.newId().toString())
            .issueTime(Date.from(now))
            .expirationTime(Date.from(expiresAt))
            .claim("tid", tenantId.toString())
            .claim("bid", branchId.toString())
            .claim("did", deviceId.toString())
            .claim(SCOPE_CLAIM, DEVICE_SCOPE)
            .build();
    SignedJWT jwt =
        new SignedJWT(
            new JWSHeader.Builder(JWSAlgorithm.ES256)
                .keyID(keys.signingKey().getKeyID())
                .type(JOSEObjectType.JWT)
                .build(),
            claims);
    try {
      jwt.sign(new ECDSASigner(keys.signingKey()));
    } catch (JOSEException e) {
      throw new IllegalStateException("Can't sign a device token", e);
    }
    return new IssuedToken(jwt.serialize(), expiresAt);
  }

  /**
   * Who a token is for.
   *
   * @param userId the user ({@code sub})
   * @param tenantId the shop ({@code tid})
   * @param branchId the branch ({@code bid}), or null
   * @param deviceId the register ({@code did}), or null
   * @param roleIds the user's roles ({@code roles})
   * @param tokenVersion {@code app_user.token_version} ({@code ver})
   * @param twoStepSetupOnly the token works only for setting up two-step sign-in ({@code scp}
   *     {@value #TWO_STEP_SETUP_SCOPE}, AUTN-08): an owner who hasn't set it up yet
   * @param sessionId the refresh-token family of the sign-in it came from ({@code sid}, ADMA-11),
   *     or null: so the person's sessions can say which is this one
   */
  public record Subject(
      UUID userId,
      UUID tenantId,
      UUID branchId,
      UUID deviceId,
      List<UUID> roleIds,
      int tokenVersion,
      boolean twoStepSetupOnly,
      UUID sessionId) {

    public Subject {
      Objects.requireNonNull(userId, "userId");
      Objects.requireNonNull(tenantId, "tenantId");
      roleIds = List.copyOf(roleIds);
    }

    /** A token not tied to a sign-in's refresh tokens. */
    public Subject(
        UUID userId,
        UUID tenantId,
        UUID branchId,
        UUID deviceId,
        List<UUID> roleIds,
        int tokenVersion,
        boolean twoStepSetupOnly) {
      this(userId, tenantId, branchId, deviceId, roleIds, tokenVersion, twoStepSetupOnly, null);
    }

    /** A token for everything the person's roles allow. */
    public Subject(
        UUID userId,
        UUID tenantId,
        UUID branchId,
        UUID deviceId,
        List<UUID> roleIds,
        int tokenVersion) {
      this(userId, tenantId, branchId, deviceId, roleIds, tokenVersion, false, null);
    }
  }

  /**
   * A signed access token.
   *
   * @param value the compact JWT, sent as {@code Authorization: Bearer …}
   * @param expiresAt when it stops being accepted
   */
  public record IssuedToken(String value, Instant expiresAt) {}
}
