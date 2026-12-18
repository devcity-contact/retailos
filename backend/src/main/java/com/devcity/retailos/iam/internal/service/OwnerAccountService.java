package com.devcity.retailos.iam.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.iam.internal.model.RoleAssignment;
import com.devcity.retailos.iam.internal.model.SignedInProfile;
import com.devcity.retailos.iam.internal.repository.AccountLinkRepository.Purpose;
import com.devcity.retailos.iam.internal.repository.RoleRepository;
import com.devcity.retailos.iam.internal.repository.SignInRepository;
import com.devcity.retailos.iam.internal.repository.UserRepository;
import com.devcity.retailos.iam.internal.repository.UserRoleRepository;
import com.devcity.retailos.platform.error.InvalidField;
import com.devcity.retailos.platform.error.InvalidRequestException;
import com.devcity.retailos.tenancy.TenancyApi;
import com.devcity.retailos.tenancy.spi.ShopOwners;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

/**
 * A new shop's owner (BIZ-01), for Tenancy's sign-up: an account holding the built-in Owner role in
 * every branch, which can't sign in until the owner opens the e-mailed link, valid for 2 days, on
 * {@link PasswordLinks}. Signing in with the right password before then sends a new one ({@code 403
 * AUTH-015}).
 */
@Service
public class OwnerAccountService implements ShopOwners {

  static final Duration LINK_LIFETIME = Duration.ofDays(2);

  /** The built-in role the owner holds, as {@code seed_tenant_reference_data} names it (DB-11). */
  static final String OWNER_ROLE = "Owner";

  private final UserRepository users;
  private final RoleRepository roles;
  private final UserRoleRepository userRoles;
  private final SignInRepository people;
  private final PasswordHasher passwords;
  private final PasswordPolicy policy;
  private final PasswordLinks links;
  private final TenancyApi tenancy;
  private final AuditApi audit;

  public OwnerAccountService(
      UserRepository users,
      RoleRepository roles,
      UserRoleRepository userRoles,
      SignInRepository people,
      PasswordHasher passwords,
      PasswordPolicy policy,
      PasswordLinks links,
      TenancyApi tenancy,
      AuditApi audit) {
    this.users = users;
    this.roles = roles;
    this.userRoles = userRoles;
    this.people = people;
    this.passwords = passwords;
    this.policy = policy;
    this.links = links;
    this.tenancy = tenancy;
    this.audit = audit;
  }

  @Override
  public UUID addOwner(String fullName, String email, String password) {
    List<InvalidField> problems = policy.check("password", password);
    if (!problems.isEmpty()) {
      throw new InvalidRequestException(problems);
    }
    UUID ownerRole =
        roles
            .builtIn(OWNER_ROLE)
            .orElseThrow(() -> new IllegalStateException("The new shop has no Owner role"));
    UUID id;
    try {
      id = users.createOwner(fullName, email, passwords.hash(password));
    } catch (DuplicateKeyException e) {
      throw new InvalidRequestException("email", InvalidField.EMAIL_TAKEN);
    }
    userRoles.add(id, new RoleAssignment(ownerRole, null), id);
    audit.record(
        AuditEntry.of("user.created", "app_user", id)
            .after(Map.of("withEmail", true, "role", OWNER_ROLE))
            .by(id));
    return id;
  }

  @Override
  public void sendEmailConfirmation(UUID tenantId, UUID ownerId, Locale language) {
    links.send(
        tenantId,
        ownerId,
        Purpose.EMAIL_VERIFICATION,
        LINK_LIFETIME,
        () -> {
          SignedInProfile owner =
              people
                  .profile(ownerId)
                  .filter(found -> found.email() != null)
                  .orElseThrow(() -> new IllegalStateException("No owner " + ownerId));
          return new PasswordLinks.LinkMail(
              owner.email(),
              language,
              "email-confirmation",
              "/confirm-email",
              owner.fullName(),
              tenancy.name().orElse("RetailOS"));
        });
  }

  @Override
  public void confirmEmail(String token) {
    links.confirmEmail(token);
  }
}
