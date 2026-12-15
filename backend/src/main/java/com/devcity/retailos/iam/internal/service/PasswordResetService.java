package com.devcity.retailos.iam.internal.service;

import com.devcity.retailos.iam.IamError;
import com.devcity.retailos.iam.internal.model.AccountLink;
import com.devcity.retailos.iam.internal.model.SignInAccount;
import com.devcity.retailos.iam.internal.repository.AccountLinkRepository;
import com.devcity.retailos.iam.internal.repository.AccountLinkRepository.Purpose;
import com.devcity.retailos.iam.internal.repository.RefreshTokenRepository;
import com.devcity.retailos.iam.internal.repository.SignInRepository;
import com.devcity.retailos.platform.config.RetailOsProperties;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.error.InvalidField;
import com.devcity.retailos.platform.error.InvalidRequestException;
import com.devcity.retailos.platform.mail.Mail;
import com.devcity.retailos.platform.mail.MailSender;
import com.devcity.retailos.platform.time.BusinessCalendar;
import com.devcity.retailos.platform.web.RequestContext;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Password reset by e-mail (AUTN-14, ../Doc/security.html#authn).
 *
 * <ol>
 *   <li>{@link #request}: for an e-mail with an account, a one-time link valid for 30 minutes,
 *       replacing any earlier unused one, e-mailed in the caller's language. Asking again within a
 *       minute sends nothing more. The caller always gets the same answer, at the same speed: the
 *       e-mail goes out on another thread after the link is committed, so whether an account exists
 *       doesn't show. A failed send is logged; the person asks again.
 *   <li>{@link #confirm}: the link's token and a new password that passes the password policy
 *       (AUTN-02). The link is used up, the password replaced, and the person signed out
 *       everywhere: their token version is raised (AUTN-12) and every refresh token revoked.
 * </ol>
 */
@Service
public class PasswordResetService {

  static final Duration LINK_LIFETIME = Duration.ofMinutes(30);
  static final Duration ONE_PER = Duration.ofMinutes(1);
  private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);

  private final SignInRepository accounts;
  private final AccountLinkRepository links;
  private final RefreshTokenRepository refreshTokens;
  private final TokenVersions tokenVersions;
  private final PasswordHasher passwords;
  private final PasswordPolicy policy;
  private final MailSender mail;
  private final TaskExecutor background;
  private final BusinessCalendar calendar;
  private final TransactionTemplate transactions;
  private final String resetPage;

  public PasswordResetService(
      SignInRepository accounts,
      AccountLinkRepository links,
      RefreshTokenRepository refreshTokens,
      TokenVersions tokenVersions,
      PasswordHasher passwords,
      PasswordPolicy policy,
      MailSender mail,
      @Qualifier("applicationTaskExecutor") TaskExecutor background,
      BusinessCalendar calendar,
      PlatformTransactionManager transactionManager,
      RetailOsProperties properties) {
    this.accounts = accounts;
    this.links = links;
    this.refreshTokens = refreshTokens;
    this.tokenVersions = tokenVersions;
    this.passwords = passwords;
    this.policy = policy;
    this.mail = mail;
    this.background = background;
    this.calendar = calendar;
    this.transactions = new TransactionTemplate(transactionManager);
    this.resetPage =
        properties.web().allowedOrigins().getFirst().toString().replaceAll("/$", "")
            + "/reset-password#token=";
  }

  /** Sends a reset link to the account with this e-mail, if there is one; otherwise nothing. */
  public void request(String email, Locale language) {
    Optional<SignInAccount> found = accounts.account(email.strip());
    if (found.isEmpty()) {
      log.info("Password reset asked for an e-mail with no account");
      return;
    }
    SignInAccount account = found.get();
    String token =
        inShop(
            account.tenantId(),
            () -> {
              Instant now = calendar.now();
              if (links.madeSince(account.userId(), Purpose.PASSWORD_RESET, now.minus(ONE_PER))) {
                return null;
              }
              links.replaceUnused(account.userId(), Purpose.PASSWORD_RESET, now);
              String newToken = OpaqueTokens.newToken(account.tenantId());
              links.add(
                  account.userId(),
                  Purpose.PASSWORD_RESET,
                  OpaqueTokens.hash(newToken),
                  now.plus(LINK_LIFETIME));
              return newToken;
            });
    if (token == null) {
      log.info(
          "Password reset for user {} asked again within a minute: not sent", account.userId());
      return;
    }
    String to = email.strip();
    background.execute(() -> {
      try {
        mail.send(new Mail(to, language, "password-reset", to, resetPage + token));
      } catch (RuntimeException e) {
        log.warn("Password reset e-mail for user {} not sent", account.userId(), e);
      }
    });
  }

  /**
   * Sets a new password from a reset link and signs the person out everywhere.
   *
   * @throws InvalidRequestException {@code VAL-001} for a password the policy refuses
   * @throws DomainException {@code AUTH-009} for a link that is unknown, used, replaced or expired
   */
  public void confirm(String token, String newPassword) {
    List<InvalidField> problems = policy.check("newPassword", newPassword);
    if (!problems.isEmpty()) {
      throw new InvalidRequestException(problems);
    }
    UUID tenantId = OpaqueTokens.tenantOf(token);
    if (tenantId == null) {
      throw new DomainException(IamError.LINK_INVALID);
    }
    UUID userId =
        inShop(
            tenantId,
            () -> {
              Instant now = calendar.now();
              AccountLink link =
                  links.find(OpaqueTokens.hash(token), Purpose.PASSWORD_RESET).orElse(null);
              if (link == null
                  || link.usedAt() != null
                  || !link.expiresAt().isAfter(now)
                  || !links.use(link.id(), now)) {
                return null;
              }
              accounts.replacePasswordHash(link.userId(), passwords.hash(newPassword));
              tokenVersions.raise(tenantId, link.userId());
              refreshTokens.revokeAllOf(link.userId(), now);
              return link.userId();
            });
    if (userId == null) {
      throw new DomainException(IamError.LINK_INVALID);
    }
    log.info("User {} set a new password from a reset link: signed out everywhere", userId);
  }

  private <T> T inShop(UUID tenantId, java.util.function.Supplier<T> work) {
    RequestContext context =
        RequestContext.current()
            .orElseGet(() -> RequestContext.forBackgroundWork(tenantId))
            .signedIn(tenantId, null, null);
    return context.call(() -> transactions.execute(status -> work.get()));
  }
}
