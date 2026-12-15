package com.devcity.retailos.iam.internal.service;

import com.devcity.retailos.iam.internal.model.SignInAccount;
import com.devcity.retailos.iam.internal.repository.AccountLinkRepository.Purpose;
import com.devcity.retailos.iam.internal.repository.SignInRepository;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.error.InvalidRequestException;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Password reset by e-mail (AUTN-14, ../Doc/security.html#authn), on {@link PasswordLinks}.
 *
 * <ol>
 *   <li>{@link #request}: for an e-mail with an account, a one-time link valid for 30 minutes,
 *       e-mailed in the caller's language, at most one a minute. The caller always gets the same
 *       answer at the same speed, so whether an account exists doesn't show.
 *   <li>{@link #confirm}: a new password from the link; the person is signed out everywhere.
 * </ol>
 */
@Service
public class PasswordResetService {

  static final Duration LINK_LIFETIME = Duration.ofMinutes(30);
  private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);

  private final SignInRepository accounts;
  private final PasswordLinks links;

  public PasswordResetService(SignInRepository accounts, PasswordLinks links) {
    this.accounts = accounts;
    this.links = links;
  }

  /** Sends a reset link to the account with this e-mail, if there is one; otherwise nothing. */
  public void request(String email, Locale language) {
    Optional<SignInAccount> found = accounts.account(email.strip());
    if (found.isEmpty()) {
      log.info("Password reset asked for an e-mail with no account");
      return;
    }
    SignInAccount account = found.get();
    String to = email.strip();
    links.send(
        account.tenantId(),
        account.userId(),
        Purpose.PASSWORD_RESET,
        LINK_LIFETIME,
        () -> new PasswordLinks.LinkMail(to, language, "password-reset", "/reset-password", to));
  }

  /**
   * Sets a new password from a reset link and signs the person out everywhere.
   *
   * @throws InvalidRequestException {@code VAL-001} for a password the policy refuses
   * @throws DomainException {@code AUTH-009} for a link that is unknown, used, replaced or expired
   */
  public void confirm(String token, String newPassword) {
    links.setPassword(token, Purpose.PASSWORD_RESET, newPassword, "newPassword");
  }
}
