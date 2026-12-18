package com.devcity.retailos.iam.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.iam.IamError;
import com.devcity.retailos.iam.Permission;
import com.devcity.retailos.iam.internal.model.Role;
import com.devcity.retailos.iam.internal.repository.RoleRepository;
import com.devcity.retailos.platform.error.CommonError;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.error.InvalidField;
import com.devcity.retailos.platform.error.InvalidRequestException;
import com.devcity.retailos.platform.web.ExpectedVersion;
import com.devcity.retailos.tenancy.PlanFeature;
import com.devcity.retailos.tenancy.TenancyApi;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The shop's roles (AUTZ-02, ../Doc/security.html#rbac): the six built-in ones, copied and never
 * edited, and the shop's own, made from the same permission catalog.
 *
 * <p>Whoever makes or changes a role may grant only permissions they hold in every branch
 * themselves, so nobody can write themselves a stronger role than their own: {@code 403 AUTH-003}
 * names the first one they lack. Who may make roles at all is the endpoint's {@code @PreAuthorize}
 * ({@code user.manage} in every branch).
 *
 * <p>The audit entries come with AUDT-03.
 */
@Service
public class RoleService {

  private final RoleRepository roles;
  private final AccessService access;
  private final TenancyApi tenancy;

  private final AuditApi audit;

  public RoleService(
      RoleRepository roles, AccessService access, TenancyApi tenancy, AuditApi audit) {
    this.roles = roles;
    this.access = access;
    this.tenancy = tenancy;
    this.audit = audit;
  }

  @Transactional(readOnly = true)
  public List<Role> roles() {
    return roles.all();
  }

  /**
   * A new custom role.
   *
   * @throws InvalidRequestException {@code NAME_TAKEN} on {@code name}
   * @throws DomainException {@code 403 AUTH-003} for a permission the person doesn't hold; {@code
   *     403 PLAN-001} on a plan without custom roles (BIZ-06)
   */
  @Transactional
  public Role create(UUID by, String name, Collection<Permission> permissions) {
    String trimmed = name.strip();
    Set<Permission> granted = EnumSet.copyOf(permissions);
    mayGrant(by, granted);
    tenancy.requireFeature(PlanFeature.CUSTOM_ROLES);
    if (roles.nameTaken(trimmed, null)) {
      throw nameTaken();
    }
    try {
      UUID id = roles.create(trimmed, granted, by);
      Role made = roles.find(id).orElseThrow();
      audit.record(AuditEntry.of("role.created", "role", id).after(state(made)));
      return made;
    } catch (DuplicateKeyException e) {
      // Someone else took the name since the check.
      throw nameTaken();
    }
  }

  /**
   * Renames a custom role and sets what it grants.
   *
   * @throws DomainException {@code 404 REQ-001} if the shop has no such role, {@code 409 AUTH-011}
   *     for a built-in one, {@code 412 REQ-006} if it changed since the caller read it, {@code 403
   *     AUTH-003} for an added permission the person doesn't hold
   * @throws InvalidRequestException {@code NAME_TAKEN} on {@code name}
   */
  @Transactional
  public Role change(
      UUID by, UUID id, ExpectedVersion expected, String name, Collection<Permission> permissions) {
    Role role = roles.find(id).orElseThrow(() -> new DomainException(CommonError.NOT_FOUND));
    if (role.builtIn()) {
      throw new DomainException(IamError.ROLE_BUILT_IN);
    }
    expected.check(role.version());
    String trimmed = name.strip();
    Set<Permission> granted = EnumSet.copyOf(permissions);
    Set<Permission> added = EnumSet.copyOf(granted);
    added.removeAll(role.permissions());
    mayGrant(by, added);
    if (roles.nameTaken(trimmed, id)) {
      throw nameTaken();
    }
    try {
      if (!roles.change(id, expected.version(), trimmed, granted, by)) {
        throw new DomainException(CommonError.CHANGED);
      }
    } catch (DuplicateKeyException e) {
      throw nameTaken();
    }
    Role changed = roles.find(id).orElseThrow();
    audit.record(
        AuditEntry.of("role.changed", "role", id).before(state(role)).after(state(changed)));
    return changed;
  }

  /** What the audit log keeps of a role: its name and permission keys. */
  private static Map<String, Object> state(Role role) {
    return Map.of(
        "name",
        role.name(),
        "permissions",
        role.permissions().stream().map(Permission::key).toList());
  }

  private void mayGrant(UUID by, Set<Permission> permissions) {
    for (Permission permission : permissions) {
      if (!access.branchScope(by, permission.key()).allBranches()) {
        throw new DomainException(IamError.PERMISSION_DENIED, permission.key());
      }
    }
  }

  private static InvalidRequestException nameTaken() {
    return new InvalidRequestException("name", InvalidField.NAME_TAKEN);
  }
}
