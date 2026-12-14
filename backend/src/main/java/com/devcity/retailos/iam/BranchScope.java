package com.devcity.retailos.iam;

import java.util.Set;
import java.util.UUID;

/**
 * The branches a user may use one permission in (TNT-05, dd:user_role): every branch of the shop,
 * or only some. A role given without a branch counts in every branch; one given for a branch counts
 * only there, so a manager of branch A approves nothing in branch B.
 *
 * @param allBranches the user holds the permission through a role given for every branch
 * @param branches the branches the user holds it in through roles given for one branch; empty when
 *     {@code allBranches}
 */
public record BranchScope(boolean allBranches, Set<UUID> branches) {

  /** No branch at all: the user doesn't hold the permission. */
  public static final BranchScope NONE = new BranchScope(false, Set.of());

  /** Every branch of the shop. */
  public static final BranchScope ALL = new BranchScope(true, Set.of());

  public BranchScope {
    branches = allBranches ? Set.of() : Set.copyOf(branches);
  }

  /** Whether the permission counts in the branch. */
  public boolean includes(UUID branchId) {
    return allBranches || branches.contains(branchId);
  }

  /** Whether the permission counts in no branch. */
  public boolean isEmpty() {
    return !allBranches && branches.isEmpty();
  }
}
