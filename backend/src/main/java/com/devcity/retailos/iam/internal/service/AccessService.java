package com.devcity.retailos.iam.internal.service;

import com.devcity.retailos.iam.BranchScope;
import com.devcity.retailos.iam.IamApi;
import com.devcity.retailos.iam.RoleLimits;
import com.devcity.retailos.iam.internal.repository.RoleLimitRepository;
import com.devcity.retailos.iam.internal.repository.UserRoleRepository;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Who may do what, and in which branch (TNT-05, ../Doc/security.html#rbac). The permission check
 * behind {@code @PreAuthorize} (AUTZ-04) and manager approvals (AUTZ-06) ask it.
 */
@Service
@Transactional(readOnly = true)
public class AccessService implements IamApi {

  private final UserRoleRepository userRoles;
  private final RoleLimitRepository limits;

  public AccessService(UserRoleRepository userRoles, RoleLimitRepository limits) {
    this.userRoles = userRoles;
    this.limits = limits;
  }

  @Override
  public boolean mayActIn(UUID userId, UUID branchId, String permission) {
    Objects.requireNonNull(branchId, "branchId");
    return branchScope(userId, permission).includes(branchId);
  }

  @Override
  public BranchScope branchScope(UUID userId, String permission) {
    Objects.requireNonNull(userId, "userId");
    Objects.requireNonNull(permission, "permission");
    List<UUID> grants = userRoles.branchesWithPermission(userId, permission);
    if (grants.contains(null)) {
      return BranchScope.ALL;
    }
    return grants.isEmpty() ? BranchScope.NONE : new BranchScope(false, new HashSet<>(grants));
  }

  @Override
  public RoleLimits limitsIn(UUID userId, UUID branchId) {
    Objects.requireNonNull(userId, "userId");
    Objects.requireNonNull(branchId, "branchId");
    return RoleLimits.mostGenerous(limits.heldIn(userId, branchId));
  }
}
