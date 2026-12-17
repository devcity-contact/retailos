package com.devcity.retailos.iam.internal.service;

import com.devcity.retailos.iam.ApprovalReview;
import com.devcity.retailos.iam.BranchScope;
import com.devcity.retailos.iam.DeviceToken;
import com.devcity.retailos.iam.IamApi;
import com.devcity.retailos.iam.IamError;
import com.devcity.retailos.iam.Permission;
import com.devcity.retailos.iam.RoleLimits;
import com.devcity.retailos.iam.internal.repository.RoleLimitRepository;
import com.devcity.retailos.iam.internal.repository.UserRoleRepository;
import com.devcity.retailos.platform.error.DomainException;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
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
  private final PinService pins;
  private final AccessTokens accessTokens;

  public AccessService(
      UserRoleRepository userRoles,
      RoleLimitRepository limits,
      PinService pins,
      AccessTokens accessTokens) {
    this.userRoles = userRoles;
    this.limits = limits;
    this.pins = pins;
    this.accessTokens = accessTokens;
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

  // The PIN check counts failures and may store a stronger hash: not read-only.
  @Override
  @Transactional
  public void approve(
      UUID deviceId, UUID approverId, String pin, UUID branchId, Permission permission) {
    Objects.requireNonNull(deviceId, "deviceId");
    Objects.requireNonNull(approverId, "approverId");
    Objects.requireNonNull(branchId, "branchId");
    Objects.requireNonNull(permission, "permission");
    pins.checkPin(deviceId, approverId, pin);
    if (!mayActIn(approverId, branchId, permission.key())) {
      throw new DomainException(IamError.PERMISSION_DENIED, permission.key());
    }
  }

  @Override
  public DeviceToken deviceToken(UUID tenantId, UUID branchId, UUID deviceId) {
    AccessTokens.IssuedToken token = accessTokens.issueForDevice(tenantId, branchId, deviceId);
    return new DeviceToken(token.value(), token.expiresAt());
  }

  @Override
  public ApprovalReview review(UUID approverId, UUID branchId, Permission permission) {
    Objects.requireNonNull(branchId, "branchId");
    Objects.requireNonNull(permission, "permission");
    if (approverId == null) {
      return ApprovalReview.UNKNOWN_APPROVER;
    }
    Optional<Boolean> active = userRoles.active(approverId);
    if (active.isEmpty()) {
      return ApprovalReview.UNKNOWN_APPROVER;
    }
    if (!active.get()) {
      return ApprovalReview.APPROVER_TURNED_OFF;
    }
    return mayActIn(approverId, branchId, permission.key())
        ? ApprovalReview.HOLDS
        : ApprovalReview.NOT_ALLOWED_THERE;
  }
}
