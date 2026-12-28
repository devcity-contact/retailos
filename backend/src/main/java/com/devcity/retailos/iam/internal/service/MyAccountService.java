package com.devcity.retailos.iam.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.iam.IamError;
import com.devcity.retailos.iam.internal.model.SignInSession;
import com.devcity.retailos.iam.internal.repository.RefreshTokenRepository;
import com.devcity.retailos.iam.internal.repository.SignInRepository;
import com.devcity.retailos.platform.error.CommonError;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.error.InvalidField;
import com.devcity.retailos.platform.error.InvalidRequestException;
import com.devcity.retailos.platform.error.TooManyRequestsException;
import com.devcity.retailos.platform.time.BusinessCalendar;
import com.devcity.retailos.platform.web.RequestContext;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The signed-in person's own account, for screen A-90 (ADMA-11, ../Doc/security.html#tokens):
 * changing their password, the sign-ins they have open and ending one, and their language. Always
 * the person themselves, in their own shop: there is no one else's account to reach.
 *
 * <ul>
 *   <li>Changing the password needs the current one. A wrong one counts as a failed sign-in of the
 *       account, so guessing it meets the sign-in lockout (AUTN-07). The new one meets the policy
 *       (AUTN-02). Every other sign-in ends at once: token version raised (AUTN-12), every other
 *       refresh-token family revoked. This sign-in's family is kept, so the app refreshes and goes
 *       on.
 *   <li>A sign-in is a refresh-token family (AUTN-09); the access token's {@code sid} says which is
 *       this one.
 * </ul>
 */
@Service
public class MyAccountService {

  /** The languages the apps speak (F-1101). */
  public static final List<String> LANGUAGES = List.of("en", "si", "ta");

  private static final Logger log = LoggerFactory.getLogger(MyAccountService.class);

  /**
   * One of the person's sign-ins.
   *
   * @param session the family, its browser and times
   * @param current whether it is the one asking
   */
  public record Session(SignInSession session, boolean current) {}

  private final SignInRepository accounts;
  private final RefreshTokenRepository refreshTokens;
  private final TokenVersions tokenVersions;
  private final PasswordHasher passwords;
  private final PasswordPolicy policy;
  private final RateLimiter limits;
  private final BusinessCalendar calendar;
  private final AuditApi audit;

  public MyAccountService(
      SignInRepository accounts,
      RefreshTokenRepository refreshTokens,
      TokenVersions tokenVersions,
      PasswordHasher passwords,
      PasswordPolicy policy,
      RateLimiter limits,
      BusinessCalendar calendar,
      AuditApi audit) {
    this.accounts = accounts;
    this.refreshTokens = refreshTokens;
    this.tokenVersions = tokenVersions;
    this.passwords = passwords;
    this.policy = policy;
    this.limits = limits;
    this.calendar = calendar;
    this.audit = audit;
  }

  /**
   * Replaces the person's password and ends every other sign-in.
   *
   * @param sessionId the sign-in asking, which is kept; null keeps none
   * @throws TooManyRequestsException the account is locked after failed sign-ins
   * @throws DomainException {@code AUTH-016} for a wrong current password, or a person without one
   * @throws InvalidRequestException {@code VAL-001} for a new password the policy refuses
   */
  @Transactional
  public void changePassword(
      UUID userId, UUID sessionId, String currentPassword, String newPassword) {
    String email =
        accounts
            .profile(userId)
            .map(profile -> profile.email())
            .orElseThrow(() -> new DomainException(IamError.SIGN_IN_REQUIRED));
    if (email != null) {
      RateLimiter.Decision lock = limits.account(email);
      if (!lock.allowed()) {
        throw new TooManyRequestsException(lock.retryAfterSeconds());
      }
    }
    Optional<String> stored = accounts.passwordHash(userId);
    if (stored.isEmpty() || !passwords.check(currentPassword, stored.get()).matches()) {
      if (stored.isEmpty()) {
        passwords.checkWithoutUser(currentPassword);
      }
      if (email != null) {
        limits.accountFailed(email);
      }
      audit.recordRegardless(
          AuditEntry.of("sign_in.failed", "app_user", userId).reason("wrong current password"));
      log.info("Password change refused: wrong current password for user {}", userId);
      throw new DomainException(IamError.WRONG_CURRENT_PASSWORD);
    }
    List<InvalidField> problems = policy.check("newPassword", newPassword);
    if (!problems.isEmpty()) {
      throw new InvalidRequestException(problems);
    }
    Instant now = calendar.now();
    accounts.replacePasswordHash(userId, passwords.hash(newPassword));
    tenantOf().ifPresent(tenant -> tokenVersions.raise(tenant, userId));
    int ended = refreshTokens.revokeAllOfBut(userId, sessionId, now);
    if (email != null) {
      limits.accountSignedIn(email);
    }
    audit.record(
        AuditEntry.of("password.changed", "app_user", userId)
            .by(userId)
            .after(Map.of("otherSignInsEnded", ended)));
    log.info("User {} changed their password: {} other refresh tokens revoked", userId, ended);
  }

  /** The person's sign-ins still in use, last used first, with the one asking marked. */
  @Transactional(readOnly = true)
  public List<Session> sessions(UUID userId, UUID sessionId) {
    return refreshTokens.sessions(userId, calendar.now()).stream()
        .map(session -> new Session(session, session.id().equals(sessionId)))
        .toList();
  }

  /**
   * Ends one of the person's sign-ins: its refresh tokens are revoked, so that browser is signed
   * out at its next refresh.
   *
   * @throws DomainException {@code 404 REQ-001} for one that isn't theirs, or has already ended
   */
  @Transactional
  public void endSession(UUID userId, UUID sessionId) {
    if (refreshTokens.revokeFamilyOf(userId, sessionId, calendar.now()) == 0) {
      throw new DomainException(CommonError.NOT_FOUND);
    }
    audit.record(
        AuditEntry.of("session.ended", "app_user", userId)
            .by(userId)
            .after(Map.of("session", sessionId.toString())));
    log.info("User {} ended one of their sign-ins", userId);
  }

  /** Keeps the language the person chose: en, si or ta (checked by the caller). */
  @Transactional
  public void setLanguage(UUID userId, String language) {
    accounts.setLanguage(userId, language);
  }

  /** The language the person chose; empty until they choose. */
  @Transactional(readOnly = true)
  public Optional<String> language(UUID userId) {
    return accounts.language(userId);
  }

  private static Optional<UUID> tenantOf() {
    return RequestContext.current().map(RequestContext::tenantId);
  }
}
