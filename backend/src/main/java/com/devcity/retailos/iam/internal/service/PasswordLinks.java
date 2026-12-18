package com.devcity.retailos.iam.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.iam.IamError;
import com.devcity.retailos.iam.internal.model.AccountLink;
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
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * One-time e-mail links (dd:account_link): a password reset (AUTN-14) and an invitation (AUTN-15)
 * set a password, and work the same way apart from their purpose, lifetime and e-mail; a link that
 * confirms a new shop's e-mail address (BIZ-01) sets nothing but that.
 *
 * <ul>
 *   <li>{@link #send}: a new link replaces the person's unused one of the same purpose, unless one
 *       was made within the last minute; only its token's hash is stored. The e-mail goes out on
 *       another thread after the link is committed, so the caller's answer doesn't wait for the
 *       mail server or show whether it was sent; a failed send is logged.
 *   <li>{@link #setPassword}: a password the policy (AUTN-02) accepts, and a link of that purpose
 *       that is unused and unexpired, which is then used up. The password is set and the person
 *       signed out everywhere: token version raised (AUTN-12), every refresh token revoked. Opening
 *       the link proves the person reads the address, so a new owner's address is confirmed too.
 *   <li>{@link #confirmEmail}: a link that confirms the address, unused and unexpired, which is
 *       then used up.
 * </ul>
 */
@Component
public class PasswordLinks {

  /** Asking for another link of the same purpose sooner sends nothing. */
  static final Duration ONE_PER = Duration.ofMinutes(1);

  private static final Logger log = LoggerFactory.getLogger(PasswordLinks.class);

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
  private final String adminApp;

  private final AuditApi audit;

  public PasswordLinks(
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
      RetailOsProperties properties,
      AuditApi audit) {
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
    this.adminApp = properties.web().allowedOrigins().getFirst().toString().replaceAll("/$", "");
    this.audit = audit;
  }

  /**
   * What to e-mail with a new link.
   *
   * @param to the person's address
   * @param language the e-mail's language
   * @param template the e-mail's template, e.g. {@code password-reset}
   * @param page the admin app's page that takes the link, e.g. {@code /reset-password}
   * @param args the template's values before the link, which comes last
   */
  public record LinkMail(String to, Locale language, String template, String page, Object... args) {

    @Override
    public String toString() {
      return "LinkMail[template=" + template + "]";
    }
  }

  /**
   * Makes a link for the person, in the shop, and e-mails it.
   *
   * @param mailFor what to e-mail; called in the shop's transaction, so it may read the shop
   * @return whether a link was made; false if one of the same purpose was made within a minute
   */
  public boolean send(
      UUID tenantId, UUID userId, Purpose purpose, Duration lifetime, Supplier<LinkMail> mailFor) {
    record Made(String token, LinkMail mail) {}
    Made made =
        inShop(
            tenantId,
            () -> {
              Instant now = calendar.now();
              if (links.madeSince(userId, purpose, now.minus(ONE_PER))) {
                return null;
              }
              links.replaceUnused(userId, purpose, now);
              String token = OpaqueTokens.newToken(tenantId);
              links.add(userId, purpose, OpaqueTokens.hash(token), now.plus(lifetime));
              audit.record(
                  AuditEntry.of(
                      switch (purpose) {
                        case INVITATION -> "invitation.sent";
                        case PASSWORD_RESET -> "password_reset.sent";
                        case EMAIL_VERIFICATION -> "email_confirmation.sent";
                      },
                      "app_user",
                      userId));
              return new Made(token, mailFor.get());
            });
    if (made == null) {
      log.info("A {} link for user {} was made within a minute: not sent", purpose, userId);
      return false;
    }
    LinkMail what = made.mail();
    Object[] args = java.util.Arrays.copyOf(what.args(), what.args().length + 1);
    args[args.length - 1] = adminApp + what.page() + "#token=" + made.token();
    background.execute(() -> {
      try {
        mail.send(new Mail(what.to(), what.language(), what.template(), args));
      } catch (RuntimeException e) {
        log.warn("The {} e-mail for user {} wasn't sent", purpose, userId, e);
      }
    });
    return true;
  }

  /**
   * Sets a new password with a link of this purpose and signs the person out everywhere.
   *
   * @param field the request's field for the password, for {@code VAL-001}
   * @return the person's id
   * @throws InvalidRequestException {@code VAL-001} for a password the policy refuses
   * @throws DomainException {@code AUTH-009} for a link that is unknown, used, replaced or expired
   */
  public UUID setPassword(String token, Purpose purpose, String password, String field) {
    List<InvalidField> problems = policy.check(field, password);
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
              AccountLink link = use(token, purpose, now);
              if (link == null) {
                return null;
              }
              accounts.replacePasswordHash(link.userId(), passwords.hash(password));
              accounts.confirmEmail(link.userId());
              tokenVersions.raise(tenantId, link.userId());
              refreshTokens.revokeAllOf(link.userId(), now);
              audit.record(
                  AuditEntry.of(
                          purpose == Purpose.INVITATION ? "invitation.accepted" : "password.reset",
                          "app_user",
                          link.userId())
                      .by(link.userId()));
              return link.userId();
            });
    if (userId == null) {
      throw new DomainException(IamError.LINK_INVALID);
    }
    log.info("User {} set a password with a {} link: signed out everywhere", userId, purpose);
    return userId;
  }

  /**
   * Confirms a new shop's owner's e-mail address with a link of that purpose (BIZ-01): they can
   * sign in from now on.
   *
   * @return the person's id
   * @throws DomainException {@code AUTH-009} for a link that is unknown, used, replaced or expired
   */
  public UUID confirmEmail(String token) {
    UUID tenantId = OpaqueTokens.tenantOf(token);
    if (tenantId == null) {
      throw new DomainException(IamError.LINK_INVALID);
    }
    UUID userId =
        inShop(
            tenantId,
            () -> {
              AccountLink link = use(token, Purpose.EMAIL_VERIFICATION, calendar.now());
              if (link == null) {
                return null;
              }
              accounts.confirmEmail(link.userId());
              audit.record(
                  AuditEntry.of("email.confirmed", "app_user", link.userId()).by(link.userId()));
              return link.userId();
            });
    if (userId == null) {
      throw new DomainException(IamError.LINK_INVALID);
    }
    log.info("User {} confirmed their e-mail address", userId);
    return userId;
  }

  /**
   * Uses up the current shop's link of this purpose with this token, if it is unused and unexpired.
   *
   * @return the link, or {@code null} for one that is unknown, used, replaced or expired
   */
  private AccountLink use(String token, Purpose purpose, Instant now) {
    AccountLink link = links.find(OpaqueTokens.hash(token), purpose).orElse(null);
    if (link == null
        || link.usedAt() != null
        || !link.expiresAt().isAfter(now)
        || !links.use(link.id(), now)) {
      return null;
    }
    return link;
  }

  /** Runs the work in a transaction as the shop. */
  <T> T inShop(UUID tenantId, Supplier<T> work) {
    RequestContext context =
        RequestContext.current()
            .orElseGet(() -> RequestContext.forBackgroundWork(tenantId))
            .signedIn(tenantId, null, null);
    return context.call(() -> transactions.execute(status -> work.get()));
  }
}
