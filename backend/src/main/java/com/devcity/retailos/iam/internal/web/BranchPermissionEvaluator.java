package com.devcity.retailos.iam.internal.web;

import com.devcity.retailos.iam.BranchScope;
import com.devcity.retailos.iam.IamApi;
import com.devcity.retailos.iam.Permission;
import java.io.Serializable;
import java.util.UUID;
import org.springframework.security.access.PermissionEvaluator;
import org.springframework.security.core.Authentication;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * What {@code @PreAuthorize("hasPermission(where, 'permission')")} asks (AUTZ-04,
 * ../Doc/security.html#rbac): whether the signed-in person holds the permission, through any of
 * their roles, where the endpoint needs it (TNT-05):
 *
 * <ul>
 *   <li>a branch id (e.g. {@code #branchId}): in that branch;
 *   <li>{@code '*'}, or {@code null} (no branch given): in every branch, such as an owner's
 *       settings;
 *   <li>{@code 'any'}: in at least one branch, for a list the endpoint then limits to the branches
 *       the person may see ({@code IamApi.branchScope}).
 * </ul>
 *
 * <p>A refusal records the permission on the request, so the answer, {@code 403 AUTH-003}, can name
 * it. An unknown permission key is a mistake in the code: it fails loudly, and the {@code
 * known-permissions} architecture rule catches it before it runs.
 */
class BranchPermissionEvaluator implements PermissionEvaluator {

  /** The request attribute that holds the refused permission's key. */
  static final String REFUSED = BranchPermissionEvaluator.class.getName() + ".refused";

  static final String EVERY_BRANCH = "*";
  static final String ANY_BRANCH = "any";

  private final IamApi access;

  BranchPermissionEvaluator(IamApi access) {
    this.access = access;
  }

  @Override
  public boolean hasPermission(Authentication authentication, Object where, Object permissionKey) {
    Permission permission =
        Permission.of(String.valueOf(permissionKey))
            .orElseThrow(
                () -> new IllegalArgumentException("No such permission: " + permissionKey));
    if (authentication == null
        || !(authentication.getPrincipal() instanceof SignedInUser user)
        || user.deviceOnly()) {
      // Permissions are a person's: a register's own token holds none (DEVC-04).
      return refused(permission);
    }
    BranchScope scope = access.branchScope(user.userId(), permission.key());
    boolean holds =
        switch (where) {
          case UUID branch -> scope.includes(branch);
          case null -> scope.allBranches();
          case String text when EVERY_BRANCH.equals(text) -> scope.allBranches();
          case String text when ANY_BRANCH.equals(text) -> !scope.isEmpty();
          case String text -> scope.includes(UUID.fromString(text));
          default ->
              throw new IllegalArgumentException(
                  "hasPermission takes a branch id, '*' or 'any', not " + where.getClass());
        };
    return holds || refused(permission);
  }

  /** Not used: RetailOS checks permissions by where, never by an object's type and id. */
  @Override
  public boolean hasPermission(
      Authentication authentication, Serializable targetId, String targetType, Object permission) {
    throw new UnsupportedOperationException("Use hasPermission(where, 'permission')");
  }

  private static boolean refused(Permission permission) {
    RequestAttributes request = RequestContextHolder.getRequestAttributes();
    if (request != null) {
      request.setAttribute(REFUSED, permission.key(), RequestAttributes.SCOPE_REQUEST);
    }
    return false;
  }
}
