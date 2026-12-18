package com.devcity.retailos.iam.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.iam.BranchScope;
import com.devcity.retailos.iam.IamError;
import com.devcity.retailos.iam.Permission;
import com.devcity.retailos.iam.internal.model.Role;
import com.devcity.retailos.iam.internal.model.RoleAssignment;
import com.devcity.retailos.iam.internal.repository.RoleRepository;
import com.devcity.retailos.iam.internal.repository.UserRoleRepository;
import com.devcity.retailos.platform.error.CommonError;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.error.InvalidField;
import com.devcity.retailos.platform.error.InvalidRequestException;
import com.devcity.retailos.tenancy.PlanFeature;
import com.devcity.retailos.tenancy.TenancyApi;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Which roles a person holds, and where (AUTZ-03, ../Doc/security.html#rbac): a role for one
 * branch, or for every branch of the shop. The users API (AUTZ-07) sets them through {@link
 * #assign}.
 *
 * <p>The person making the change, by role and branch:
 *
 * <ul>
 *   <li>needs {@code user.manage} wherever an added or removed role applies: a branch manager
 *       changes only their own branch's, and only someone who manages users in every branch gives
 *       or takes a role for every branch;
 *   <li>gives only roles whose permissions they hold there themselves, so nobody hands out more
 *       than they have ({@code 403 AUTH-003} names the first one they lack);
 *   <li>can't leave the shop with nobody who manages users in every branch ({@code 409 AUTH-012}).
 * </ul>
 *
 * <p>A change raises the person's token version in the database (V9's {@code user_role_changed}),
 * so their old tokens stop working at once (AUTN-12). The audit entries come with AUDT-03.
 */
@Service
public class RoleAssignmentService {

  private final UserRoleRepository userRoles;
  private final RoleRepository roles;
  private final AccessService access;
  private final TenancyApi tenancy;

  private final AuditApi audit;

  public RoleAssignmentService(
      UserRoleRepository userRoles,
      RoleRepository roles,
      AccessService access,
      TenancyApi tenancy,
      AuditApi audit) {
    this.userRoles = userRoles;
    this.roles = roles;
    this.access = access;
    this.tenancy = tenancy;
    this.audit = audit;
  }

  /** The roles the user holds, and where. */
  @Transactional(readOnly = true)
  public List<RoleAssignment> assignmentsOf(UUID userId) {
    if (!userRoles.userExists(userId)) {
      throw new DomainException(CommonError.NOT_FOUND);
    }
    return userRoles.assignmentsOf(userId);
  }

  /**
   * Makes the user hold exactly these roles, there: the ones not asked for any more are taken away,
   * new ones given, and the ones kept left alone.
   *
   * @param by who makes the change
   * @param wanted in the request's order, so a field error names its place: {@code
   *     roles[1].branchId}
   * @return what the user holds now
   * @throws DomainException {@code 404 REQ-001} for a user the shop doesn't have, {@code 403
   *     AUTH-003} for a change the person may not make, {@code 403 PLAN-001} for a new role limited
   *     to one branch on a plan without branch managers (BIZ-06), {@code 409 AUTH-012} if nobody
   *     would be left to manage users in every branch
   * @throws InvalidRequestException {@code INVALID} on {@code roles[i].roleId} for a role the shop
   *     doesn't have, or on {@code roles[i].branchId} for a branch
   */
  @Transactional
  public List<RoleAssignment> assign(UUID by, UUID userId, List<RoleAssignment> wanted) {
    if (!userRoles.userExists(userId)) {
      throw new DomainException(CommonError.NOT_FOUND);
    }
    Map<UUID, Role> rolesById = check(wanted);

    Set<RoleAssignment> target = new LinkedHashSet<>(wanted);
    List<RoleAssignment> current = userRoles.assignmentsOf(userId);
    List<RoleAssignment> removed = new ArrayList<>(current);
    removed.removeAll(target);
    List<RoleAssignment> added = new ArrayList<>(target);
    added.removeAll(current);

    for (RoleAssignment change : removed) {
      mayManageUsers(by, change);
    }
    for (RoleAssignment change : added) {
      mayManageUsers(by, change);
      for (Permission permission : rolesById.get(change.roleId()).permissions()) {
        if (!holds(by, permission, change)) {
          throw new DomainException(IamError.PERMISSION_DENIED, permission.key());
        }
      }
    }

    if (added.stream().anyMatch(change -> !change.everyBranch())) {
      // Roles kept from a trial or a bigger plan stay; only new branch-only ones need the plan.
      tenancy.requireFeature(PlanFeature.CUSTOM_ROLES);
    }

    int managersBefore = removed.isEmpty() ? 0 : userRoles.everyBranchUserManagers();
    removed.forEach(change -> userRoles.remove(userId, change));
    added.forEach(change -> userRoles.add(userId, change, by));
    if (managersBefore > 0 && userRoles.everyBranchUserManagers() == 0) {
      throw new DomainException(IamError.LAST_USER_MANAGER);
    }
    List<RoleAssignment> now = userRoles.assignmentsOf(userId);
    if (!removed.isEmpty() || !added.isEmpty()) {
      audit.record(
          AuditEntry.of("user.roles_changed", "app_user", userId).before(current).after(now));
    }
    return now;
  }

  /** Every role and branch asked for is the shop's: the roles, by id. */
  private Map<UUID, Role> check(List<RoleAssignment> wanted) {
    Map<UUID, Role> found = new HashMap<>();
    List<InvalidField> invalid = new ArrayList<>();
    for (int i = 0; i < wanted.size(); i++) {
      RoleAssignment assignment = wanted.get(i);
      Role role = found.computeIfAbsent(assignment.roleId(), id -> roles.find(id).orElse(null));
      if (role == null) {
        found.remove(assignment.roleId());
        invalid.add(InvalidField.of("roles[" + i + "].roleId", InvalidField.INVALID));
      }
      if (!assignment.everyBranch() && !tenancy.branchOpen(assignment.branchId())) {
        invalid.add(InvalidField.of("roles[" + i + "].branchId", InvalidField.INVALID));
      }
    }
    if (!invalid.isEmpty()) {
      throw new InvalidRequestException(invalid);
    }
    return found;
  }

  private void mayManageUsers(UUID by, RoleAssignment change) {
    if (!holds(by, Permission.USER_MANAGE, change)) {
      throw new DomainException(IamError.PERMISSION_DENIED, Permission.USER_MANAGE.key());
    }
  }

  /** Whether the person holds the permission everywhere the assignment applies. */
  private boolean holds(UUID by, Permission permission, RoleAssignment where) {
    BranchScope scope = access.branchScope(by, permission.key());
    return where.everyBranch() ? scope.allBranches() : scope.includes(where.branchId());
  }
}
