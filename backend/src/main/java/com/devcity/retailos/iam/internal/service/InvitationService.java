package com.devcity.retailos.iam.internal.service;

import com.devcity.retailos.iam.IamError;
import com.devcity.retailos.iam.internal.model.SignedInProfile;
import com.devcity.retailos.iam.internal.repository.AccountLinkRepository.Purpose;
import com.devcity.retailos.iam.internal.repository.SignInRepository;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.error.InvalidRequestException;
import com.devcity.retailos.tenancy.TenancyApi;
import java.time.Duration;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Inviting a person to their shop's RetailOS (AUTN-15, ../Doc/security.html#authn), on {@link
 * PasswordLinks}: an e-mailed one-time link, valid for 7 days, with which they set their first
 * password. The users API (AUTZ-07) invites a person when it adds them. If their role needs
 * two-step sign-in, their first sign-in gives a token that only sets it up (AUTN-08).
 */
@Service
public class InvitationService {

  static final Duration LINK_LIFETIME = Duration.ofDays(7);

  private final SignInRepository people;
  private final PasswordLinks links;
  private final TenancyApi tenancy;

  public InvitationService(SignInRepository people, PasswordLinks links, TenancyApi tenancy) {
    this.people = people;
    this.links = links;
    this.tenancy = tenancy;
  }

  /**
   * E-mails the person an invitation, replacing an unused earlier one; nothing more within a
   * minute.
   *
   * @param language the e-mail's language: the person's, as the inviter chose it
   * @return whether an invitation was sent
   * @throws DomainException {@code AUTH-001} for a person who isn't the shop's, is turned off or
   *     has no e-mail address
   */
  public boolean invite(UUID tenantId, UUID userId, Locale language) {
    return links.send(
        tenantId,
        userId,
        Purpose.INVITATION,
        LINK_LIFETIME,
        () -> {
          SignedInProfile person =
              people
                  .profile(userId)
                  .filter(found -> found.email() != null)
                  .orElseThrow(() -> new DomainException(IamError.SIGN_IN_REQUIRED));
          String shop = tenancy.name().orElse("RetailOS");
          return new PasswordLinks.LinkMail(
              person.email(),
              language,
              "invitation",
              "/accept-invitation",
              person.fullName(),
              shop);
        });
  }

  /**
   * Sets the invited person's first password.
   *
   * @throws InvalidRequestException {@code VAL-001} for a password the policy refuses
   * @throws DomainException {@code AUTH-009} for a link that is unknown, used, replaced or expired
   */
  public void accept(String token, String password) {
    links.setPassword(token, Purpose.INVITATION, password, "password");
  }
}
