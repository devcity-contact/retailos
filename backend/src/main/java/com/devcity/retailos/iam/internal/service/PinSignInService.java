package com.devcity.retailos.iam.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.iam.IamError;
import com.devcity.retailos.iam.internal.model.PinStaff;
import com.devcity.retailos.iam.internal.model.SignedInProfile;
import com.devcity.retailos.iam.internal.repository.SignInRepository;
import com.devcity.retailos.iam.internal.repository.UserRoleRepository;
import com.devcity.retailos.platform.error.DomainException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Staff signing in with their PIN on an enrolled register, online (DEVC-04, ../Doc/security.html
 * #authn, screen R-02). The register asks with its own token, so the shop, branch and device are
 * the token's. The PIN is checked as AUTN-16 does (five wrong in a row lock the register for five
 * minutes, each audited); the person must then hold a role at the register's branch. They get their
 * own token, bound to the device and branch. Offline, the register checks the synced PIN hash
 * instead.
 */
@Service
public class PinSignInService {

  private static final Logger log = LoggerFactory.getLogger(PinSignInService.class);

  private final PinService pins;
  private final UserRoleRepository userRoles;
  private final SignInRepository people;
  private final AccessTokens tokens;
  private final AuditApi audit;

  public PinSignInService(
      PinService pins,
      UserRoleRepository userRoles,
      SignInRepository people,
      AccessTokens tokens,
      AuditApi audit) {
    this.pins = pins;
    this.userRoles = userRoles;
    this.people = people;
    this.tokens = tokens;
    this.audit = audit;
  }

  /**
   * Who can sign in with a PIN on a register at the branch (REGA-04): the staff screen's people.
   */
  @Transactional(readOnly = true)
  public List<PinStaff> staff(UUID branchId) {
    return userRoles.pinStaffAt(branchId);
  }

  /** The person's token and name. */
  public record SignedIn(AccessTokens.IssuedToken token, UUID userId, String fullName) {}

  /**
   * Signs the person in on the register.
   *
   * @throws com.devcity.retailos.platform.error.TooManyRequestsException the register is locked
   * @throws DomainException {@code 401 AUTH-010} for a wrong PIN or someone not of the shop; {@code
   *     403 AUTH-014} for someone with no role at this branch
   */
  @Transactional
  public SignedIn signIn(UUID tenantId, UUID branchId, UUID deviceId, UUID userId, String pin) {
    pins.checkPin(deviceId, userId, pin);
    if (!userRoles.holdsRoleIn(userId, branchId)) {
      log.info("PIN sign-in refused: user {} has no role at branch {}", userId, branchId);
      throw new DomainException(IamError.NOT_AT_THIS_BRANCH);
    }
    SignedInProfile person =
        people.profile(userId).orElseThrow(() -> new DomainException(IamError.WRONG_PIN));
    AccessTokens.IssuedToken token =
        tokens.issue(
            new AccessTokens.Subject(
                userId, tenantId, branchId, deviceId, person.roleIds(), person.tokenVersion()));
    audit.record(
        AuditEntry.of("sign_in.succeeded", "app_user", userId)
            .by(userId)
            .from(deviceId)
            .after(Map.of("method", "pin")));
    log.info("User {} signed in with a PIN on device {}", userId, deviceId);
    return new SignedIn(token, userId, person.fullName());
  }
}
