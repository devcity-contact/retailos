package com.devcity.retailos.iam.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.iam.IamError;
import com.devcity.retailos.iam.internal.model.SignedInProfile;
import com.devcity.retailos.iam.internal.model.StoredRefreshToken;
import com.devcity.retailos.iam.internal.repository.RefreshTokenRepository;
import com.devcity.retailos.iam.internal.repository.SignInRepository;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.id.Ids;
import com.devcity.retailos.platform.time.BusinessCalendar;
import com.devcity.retailos.platform.web.RequestContext;
import com.devcity.retailos.tenancy.TenancyApi;
import com.devcity.retailos.tenancy.TenancyError;
import com.devcity.retailos.tenancy.TenantStatus;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Refresh tokens (AUTN-09, ../Doc/security.html#tokens): what keeps a person signed in for longer
 * than one 10-minute access token.
 *
 * <ul>
 *   <li>Opaque: the shop's id, a dot, and 256 random bits in base64url. The shop's id lets a
 *       refresh find its shop before anything else; only a SHA-256 of the whole token is stored.
 *   <li>30 days from its last use: every refresh uses the token up and gives a new one, in the same
 *       family, for another 30 days.
 *   <li>Theft detection: a token that was already used, presented again, revokes its whole family,
 *       so whoever holds any of its tokens must sign in again.
 *   <li>A refresh re-reads the person: turned off, archived, a suspended shop, or a role that now
 *       needs two-step sign-in they haven't set up, and it is refused.
 * </ul>
 *
 * <p>The admin web app gets it in an HttpOnly cookie (AUTN-10); it never appears in JSON. Signing
 * out revokes the family (AUTN-11).
 */
@Service
public class SessionService {

  static final Duration LIFETIME = Duration.ofDays(30);
  private static final Logger log = LoggerFactory.getLogger(SessionService.class);

  /**
   * A successful refresh.
   *
   * @param accessToken the new access token
   * @param refreshToken the new refresh token, replacing the one used
   */
  public record Refreshed(AccessTokens.IssuedToken accessToken, String refreshToken) {

    @Override
    public String toString() {
      return "Refreshed[***]";
    }
  }

  /**
   * A new sign-in's first refresh token.
   *
   * @param refreshToken the token, for the cookie
   * @param sessionId its family: the sign-in, as the access token's {@code sid} (ADMA-11)
   */
  public record Started(String refreshToken, UUID sessionId) {

    @Override
    public String toString() {
      return "Started[" + sessionId + "]";
    }
  }

  /** At most this much of the browser's User-Agent is kept (refresh_token.user_agent). */
  static final int USER_AGENT_LENGTH = 300;

  private final RefreshTokenRepository refreshTokens;
  private final SignInRepository people;
  private final TwoStepService twoStep;
  private final AccessTokens accessTokens;
  private final TenancyApi tenancy;
  private final BusinessCalendar calendar;
  private final TransactionTemplate transactions;

  private final AuditApi audit;

  public SessionService(
      RefreshTokenRepository refreshTokens,
      SignInRepository people,
      TwoStepService twoStep,
      AccessTokens accessTokens,
      TenancyApi tenancy,
      BusinessCalendar calendar,
      PlatformTransactionManager transactionManager,
      AuditApi audit) {
    this.refreshTokens = refreshTokens;
    this.people = people;
    this.twoStep = twoStep;
    this.accessTokens = accessTokens;
    this.tenancy = tenancy;
    this.calendar = calendar;
    this.transactions = new TransactionTemplate(transactionManager);
    this.audit = audit;
  }

  /**
   * The first refresh token of a new sign-in. Runs in the sign-in's transaction, as the person's
   * shop.
   */
  public Started start(UUID tenantId, UUID userId) {
    return start(tenantId, userId, null);
  }

  /**
   * The first refresh token of a new sign-in from this browser.
   *
   * @param userAgent the browser's User-Agent as it sent it, or null; only to list sign-ins (A-90)
   */
  public Started start(UUID tenantId, UUID userId, String userAgent) {
    UUID family = Ids.newId();
    return new Started(issue(tenantId, userId, family, userAgent), family);
  }

  /**
   * A new access token and refresh token for a refresh token.
   *
   * @throws DomainException {@code AUTH-001} for a token that is unknown, expired, already used or
   *     revoked, or whose person can no longer sign in; {@code TEN-001} for a suspended shop
   */
  public Refreshed refresh(String token) {
    return refresh(token, null);
  }

  /**
   * A new access token and refresh token for a refresh token, from this browser.
   *
   * @param userAgent the browser's User-Agent as it sent it, or null; only to list sign-ins (A-90)
   * @throws DomainException as {@link #refresh(String)}
   */
  public Refreshed refresh(String token, String userAgent) {
    UUID tenantId = tenantOf(token);
    if (tenantId == null) {
      throw refused("not a refresh token");
    }
    RequestContext context =
        RequestContext.current()
            .orElseGet(() -> RequestContext.forBackgroundWork(tenantId))
            .signedIn(tenantId, null, null);
    Rotation rotation =
        context.call(() -> transactions.execute(status -> rotate(tenantId, token, userAgent)));
    if (rotation.newToken() == null) {
      throw refused(rotation.why());
    }
    SignedInProfile profile = rotation.profile();
    AccessTokens.IssuedToken access =
        accessTokens.issue(
            new AccessTokens.Subject(
                profile.userId(),
                profile.tenantId(),
                null,
                null,
                profile.roleIds(),
                profile.tokenVersion(),
                false,
                rotation.sessionId()));
    return new Refreshed(access, rotation.newToken());
  }

  /**
   * Signs out (AUTN-11): revokes the family of this refresh token, if it is the signed-in person's.
   * Runs as the signed-in person's shop. Another person's token, an unknown one or none changes
   * nothing: signing out always succeeds, and never tells whose a token is.
   */
  public void signOut(UUID userId, String token) {
    UUID tenantId = tenantOf(token);
    if (tenantId == null
        || !RequestContext.current().map(c -> tenantId.equals(c.tenantId())).orElse(false)) {
      return;
    }
    transactions.executeWithoutResult(status ->
        refreshTokens
            .find(hash(token))
            .filter(stored -> stored.userId().equals(userId))
            .ifPresent(stored -> {
              int revoked = refreshTokens.revokeFamily(stored.familyId(), calendar.now());
              log.info("User {} signed out: {} refresh tokens revoked", userId, revoked);
              audit.record(AuditEntry.of("session.ended", "app_user", userId));
            }));
  }

  /** What one refresh did, in the shop's transaction; committed even when refused. */
  private record Rotation(SignedInProfile profile, String newToken, UUID sessionId, String why) {

    static Rotation refused(String why) {
      return new Rotation(null, null, null, why);
    }
  }

  private Rotation rotate(UUID tenantId, String token, String userAgent) {
    Instant now = calendar.now();
    StoredRefreshToken stored = refreshTokens.find(hash(token)).orElse(null);
    if (stored == null) {
      return Rotation.refused("unknown refresh token");
    }
    if (stored.revokedAt() != null) {
      int revoked = refreshTokens.revokeFamily(stored.familyId(), now);
      log.warn(
          "A used refresh token of user {} was presented again: its family is revoked ({} tokens)",
          stored.userId(),
          revoked);
      audit.record(
          AuditEntry.of("session.reused", "app_user", stored.userId())
              .by(stored.userId())
              .after(Map.of("revokedTokens", revoked)));
      return Rotation.refused("reused refresh token");
    }
    if (!stored.expiresAt().isAfter(now)) {
      return Rotation.refused("expired refresh token");
    }
    if (!refreshTokens.useUp(stored.id(), now)) {
      refreshTokens.revokeFamily(stored.familyId(), now);
      return Rotation.refused("refresh token used at the same time");
    }
    if (tenancy.status().orElse(null) == TenantStatus.SUSPENDED) {
      throw new DomainException(TenancyError.TENANT_SUSPENDED);
    }
    SignedInProfile profile = people.profile(stored.userId()).orElse(null);
    if (profile == null
        || (twoStep.required(stored.userId()) && !twoStep.enabled(stored.userId()))) {
      refreshTokens.revokeFamily(stored.familyId(), now);
      return Rotation.refused("user " + stored.userId() + " can't sign in like this any more");
    }
    return new Rotation(
        profile,
        issue(tenantId, stored.userId(), stored.familyId(), userAgent),
        stored.familyId(),
        null);
  }

  private String issue(UUID tenantId, UUID userId, UUID familyId, String userAgent) {
    String token = OpaqueTokens.newToken(tenantId);
    refreshTokens.add(
        userId, familyId, hash(token), calendar.now().plus(LIFETIME), userAgent(userAgent));
    return token;
  }

  /**
   * The browser's User-Agent as it sent it, without surrounding spaces and cut to {@value
   * #USER_AGENT_LENGTH} characters; null for none. Only to list the person's sign-ins (A-90).
   */
  static String userAgent(String sent) {
    if (sent == null || sent.isBlank()) {
      return null;
    }
    String agent = sent.strip();
    return agent.length() > USER_AGENT_LENGTH ? agent.substring(0, USER_AGENT_LENGTH) : agent;
  }

  /** The shop's id at the front of a refresh token, or {@code null} for anything else. */
  static UUID tenantOf(String token) {
    return OpaqueTokens.tenantOf(token);
  }

  static String hash(String token) {
    return OpaqueTokens.hash(token);
  }

  private static DomainException refused(String why) {
    log.info("Refresh refused: {}", why);
    return new DomainException(IamError.SIGN_IN_REQUIRED);
  }
}
