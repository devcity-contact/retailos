package com.devcity.retailos.iam.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.iam.IamError;
import com.devcity.retailos.iam.internal.model.SignInAccount;
import com.devcity.retailos.iam.internal.model.SignedInProfile;
import com.devcity.retailos.iam.internal.repository.SignInRepository;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.error.TooManyRequestsException;
import com.devcity.retailos.platform.i18n.Messages;
import com.devcity.retailos.platform.web.RequestContext;
import com.devcity.retailos.tenancy.TenancyApi;
import com.devcity.retailos.tenancy.TenancyError;
import com.devcity.retailos.tenancy.TenantStatus;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sign-in with e-mail and password (AUTN-07, ../Doc/security.html#authn).
 *
 * <ol>
 *   <li>An account locked after failed sign-ins gets {@code 429} until the lockout ends.
 *   <li>The e-mail finds at most one account across every shop (V7). A wrong e-mail and a wrong
 *       password get the same {@code 401 AUTH-002}, and take as long, so the answer doesn't tell
 *       which e-mails have an account. Each counts as a failure for the account.
 *   <li>An account with two-step sign-in needs a code from its authenticator app, or a recovery
 *       code (AUTN-08): without one {@code 401 AUTH-004}, which isn't a failure; with a wrong one
 *       the same answer, counted as a failure. Someone whose role requires two-step sign-in and who
 *       hasn't set it up gets a token for setting it up only.
 *   <li>The rest runs as the account's shop, under row-level security: a suspended shop gets {@code
 *       403 TEN-001}; a new shop's owner who hasn't confirmed their e-mail address gets {@code 403
 *       AUTH-015}, and a new link (BIZ-01), which isn't a failure; the person's roles, token
 *       version and branches are read; a password hashed with older settings is hashed again
 *       (AUTN-01).
 *   <li>The answer is a 10-minute access token (AUTN-04) and the first refresh token of a new
 *       family (AUTN-09), except with a setup-only token.
 * </ol>
 *
 * <p>Failures are logged without the e-mail or the password; audit entries for sign-ins come with
 * AUDT-03.
 */
@Service
public class SignInService {

  private static final Logger log = LoggerFactory.getLogger(SignInService.class);

  /**
   * A successful sign-in.
   *
   * @param token the access token
   * @param profile who it is for
   * @param twoStepSetupOnly the token only sets up two-step sign-in, which the person's role
   *     requires (AUTN-08)
   * @param refreshToken the first refresh token of this sign-in (AUTN-09), or {@code null} with a
   *     setup-only token
   */
  public record SignedIn(
      AccessTokens.IssuedToken token,
      SignedInProfile profile,
      boolean twoStepSetupOnly,
      String refreshToken) {

    @Override
    public String toString() {
      return "SignedIn[user=" + profile.userId() + ", tokens=***]";
    }
  }

  private final SignInRepository accounts;
  private final PasswordHasher passwords;
  private final AccessTokens tokens;
  private final RateLimiter limits;
  private final TenancyApi tenancy;
  private final TwoStepService twoStep;
  private final SessionService sessions;
  private final TransactionTemplate transactions;
  private final AuditApi audit;
  private final OwnerAccountService owners;

  public SignInService(
      SignInRepository accounts,
      PasswordHasher passwords,
      AccessTokens tokens,
      RateLimiter limits,
      TenancyApi tenancy,
      TwoStepService twoStep,
      SessionService sessions,
      PlatformTransactionManager transactionManager,
      AuditApi audit,
      OwnerAccountService owners) {
    this.accounts = accounts;
    this.passwords = passwords;
    this.tokens = tokens;
    this.limits = limits;
    this.tenancy = tenancy;
    this.twoStep = twoStep;
    this.sessions = sessions;
    this.transactions = new TransactionTemplate(transactionManager);
    this.audit = audit;
    this.owners = owners;
  }

  /**
   * Signs the person in.
   *
   * @param twoStepCode the code from their authenticator app, or {@code null}
   * @param recoveryCode one of their recovery codes instead, or {@code null}
   * @throws TooManyRequestsException the account is locked after failed sign-ins
   * @throws DomainException {@code AUTH-002}, {@code AUTH-004}, {@code AUTH-015} or {@code TEN-001}
   */
  public SignedIn signIn(String email, String password, String twoStepCode, String recoveryCode) {
    return signIn(email, password, twoStepCode, recoveryCode, null);
  }

  /**
   * Signs in from this browser, as {@link #signIn(String, String, String, String)}.
   *
   * @param userAgent the browser's User-Agent as it sent it, or null; kept with the sign-in only to
   *     list it on A-90 (ADMA-11)
   */
  public SignedIn signIn(
      String email, String password, String twoStepCode, String recoveryCode, String userAgent) {
    RateLimiter.Decision lock = limits.account(email);
    if (!lock.allowed()) {
      throw new TooManyRequestsException(lock.retryAfterSeconds());
    }
    Optional<SignInAccount> found = accounts.account(email.strip());
    if (found.isEmpty()) {
      passwords.checkWithoutUser(password);
      return failed(email, "no such account");
    }
    SignInAccount account = found.get();
    PasswordHasher.Check check = passwords.check(password, account.passwordHash());
    if (!check.matches()) {
      auditFailure(account, "wrong password");
      return failed(email, "wrong password for user " + account.userId());
    }
    if (account.twoStep() && blank(twoStepCode) && blank(recoveryCode)) {
      // The password was right: not a failure, the app asks for the code (AUTN-08).
      throw new DomainException(IamError.TWO_STEP_NEEDED);
    }
    RequestContext context =
        RequestContext.current()
            .orElseGet(() -> RequestContext.forBackgroundWork(account.tenantId()))
            .signedIn(account.tenantId(), account.userId(), null);
    Outcome outcome =
        context.call(() ->
            transactions.execute(status -> {
              if (tenancy.status().orElse(null) == TenantStatus.SUSPENDED) {
                throw new DomainException(TenancyError.TENANT_SUSPENDED);
              }
              SignedInProfile stored = accounts.profile(account.userId()).orElse(null);
              if (stored == null) {
                return new Outcome(null, false, false, null, false);
              }
              if (accounts.emailUnverified(account.userId())) {
                return new Outcome(stored, false, false, null, true);
              }
              boolean setupOnly = false;
              if (account.twoStep()) {
                if (!twoStep.passesAtSignIn(account.userId(), twoStepCode, recoveryCode)) {
                  audit.record(
                      AuditEntry.of("sign_in.failed", "app_user", account.userId())
                          .reason("wrong two-step code"));
                  return new Outcome(stored, false, false, null, false);
                }
              } else {
                setupOnly = twoStep.required(account.userId());
              }
              if (check.needsRehash()) {
                accounts.replacePasswordHash(account.userId(), passwords.hash(password));
              }
              // A setup-only token gets no refresh token: it must sign in again (AUTN-08, AUTN-09).
              SessionService.Started session =
                  setupOnly
                      ? null
                      : sessions.start(account.tenantId(), account.userId(), userAgent);
              audit.record(
                  AuditEntry.of("sign_in.succeeded", "app_user", account.userId())
                      .after(setupOnly ? Map.of("twoStepSetupOnly", true) : null));
              return new Outcome(stored, true, setupOnly, session, false);
            }));
    if (outcome.profile() == null) {
      // Turned off or archived between the two reads.
      auditFailure(account, "turned off");
      return failed(email, "user " + account.userId() + " is no longer active");
    }
    if (outcome.emailUnconfirmed()) {
      // The password was right: not a failure. A new link, unless one went within a minute.
      owners.sendEmailConfirmation(
          account.tenantId(), account.userId(), Messages.currentLanguage());
      auditFailure(account, "e-mail not confirmed");
      log.info("Sign-in refused: user {} hasn't confirmed their e-mail", account.userId());
      throw new DomainException(IamError.EMAIL_UNCONFIRMED);
    }
    if (!outcome.passed()) {
      limits.accountFailed(email);
      log.info("Sign-in failed: wrong two-step code for user {}", account.userId());
      throw new DomainException(IamError.TWO_STEP_NEEDED);
    }
    SignedInProfile profile = outcome.profile();
    limits.accountSignedIn(email);
    AccessTokens.IssuedToken token =
        tokens.issue(
            new AccessTokens.Subject(
                profile.userId(),
                profile.tenantId(),
                null,
                null,
                profile.roleIds(),
                profile.tokenVersion(),
                outcome.setupOnly(),
                outcome.session() == null ? null : outcome.session().sessionId()));
    log.info(
        "Signed in user {} of tenant {}{}",
        profile.userId(),
        profile.tenantId(),
        outcome.setupOnly() ? ", for two-step setup only" : "");
    return new SignedIn(
        token,
        profile,
        outcome.setupOnly(),
        outcome.session() == null ? null : outcome.session().refreshToken());
  }

  /**
   * What the shop's transaction found: who, whether two-step passed, a setup-only token, an e-mail
   * address not yet confirmed.
   */
  private record Outcome(
      SignedInProfile profile,
      boolean passed,
      boolean setupOnly,
      SessionService.Started session,
      boolean emailUnconfirmed) {}

  private static boolean blank(String value) {
    return value == null || value.isBlank();
  }

  /**
   * A failed sign-in of a known account, in its shop's audit log (AUDT-03); one for an unknown
   * e-mail has no shop to go to, and is only logged.
   */
  private void auditFailure(SignInAccount account, String reason) {
    RequestContext.current()
        .orElseGet(() -> RequestContext.forBackgroundWork(account.tenantId()))
        .signedIn(account.tenantId(), account.userId(), null)
        .run(() ->
            audit.recordRegardless(
                AuditEntry.of("sign_in.failed", "app_user", account.userId()).reason(reason)));
  }

  private SignedIn failed(String email, String why) {
    limits.accountFailed(email);
    log.info("Sign-in failed: {}", why);
    throw new DomainException(IamError.WRONG_CREDENTIALS);
  }
}
