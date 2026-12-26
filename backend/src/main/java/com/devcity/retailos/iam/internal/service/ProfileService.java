package com.devcity.retailos.iam.internal.service;

import com.devcity.retailos.iam.BranchScope;
import com.devcity.retailos.iam.IamError;
import com.devcity.retailos.iam.internal.model.HeldRole;
import com.devcity.retailos.iam.internal.model.PermissionGrant;
import com.devcity.retailos.iam.internal.model.SignedInProfile;
import com.devcity.retailos.iam.internal.repository.SignInRepository;
import com.devcity.retailos.iam.internal.repository.UserRoleRepository;
import com.devcity.retailos.platform.error.DomainException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The signed-in person's own profile (ADMA-01, ADMA-04): who they are, their branches, roles and
 * permissions, for the admin app to show only what they may use. Read as the token's shop, so
 * row-level security keeps it to that shop (INV-01). The permissions are worked out as the server's
 * own checks work them out (BranchPermissionEvaluator); the server still checks every request.
 */
@Service
@Transactional(readOnly = true)
public class ProfileService {

  /**
   * The person.
   *
   * @param profile name, e-mail, shop and branches
   * @param roles the roles they hold, by name
   * @param permissions each permission they hold and where, by key
   */
  public record Me(
      SignedInProfile profile, List<HeldRole> roles, Map<String, BranchScope> permissions) {}

  private final SignInRepository accounts;
  private final UserRoleRepository userRoles;

  public ProfileService(SignInRepository accounts, UserRoleRepository userRoles) {
    this.accounts = accounts;
    this.userRoles = userRoles;
  }

  /**
   * The person's profile, roles and permissions.
   *
   * @throws DomainException {@code AUTH-001} when they are no longer an active person of the shop
   */
  public Me me(UUID userId) {
    SignedInProfile profile =
        accounts.profile(userId).orElseThrow(() -> new DomainException(IamError.SIGN_IN_REQUIRED));
    return new Me(profile, userRoles.heldRoles(userId), scopes(userRoles.permissionGrants(userId)));
  }

  /** Each permission's branches; one held for every branch counts in all of them. */
  static Map<String, BranchScope> scopes(List<PermissionGrant> grants) {
    Map<String, Set<UUID>> branches = new TreeMap<>();
    Set<String> everywhere = new HashSet<>();
    for (PermissionGrant grant : grants) {
      branches.computeIfAbsent(grant.permission(), key -> new HashSet<>());
      if (grant.branchId() == null) {
        everywhere.add(grant.permission());
      } else {
        branches.get(grant.permission()).add(grant.branchId());
      }
    }
    Map<String, BranchScope> scopes = new TreeMap<>();
    branches.forEach((permission, ids) ->
        scopes.put(
            permission,
            everywhere.contains(permission) ? BranchScope.ALL : new BranchScope(false, ids)));
    return scopes;
  }
}
