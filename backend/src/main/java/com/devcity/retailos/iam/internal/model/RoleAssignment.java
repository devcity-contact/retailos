package com.devcity.retailos.iam.internal.model;

import java.util.Objects;
import java.util.UUID;

/**
 * A role a person holds, and where (AUTZ-03, dd:user_role).
 *
 * @param branchId the one branch it applies in, or {@code null} for every branch of the shop
 */
public record RoleAssignment(UUID roleId, UUID branchId) {

  public RoleAssignment {
    Objects.requireNonNull(roleId, "roleId");
  }

  public boolean everyBranch() {
    return branchId == null;
  }
}
