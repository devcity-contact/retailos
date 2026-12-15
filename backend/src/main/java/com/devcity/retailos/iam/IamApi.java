package com.devcity.retailos.iam;

import java.util.UUID;

/**
 * What other modules may ask Identity & access (INV-08). Users and roles are the current shop's
 * ({@code RequestContext}, INV-01): a user of another shop holds nothing here. Each method runs in
 * its own read-only transaction, or joins the caller's.
 */
public interface IamApi {

  /**
   * Whether the user may do what the permission allows in the branch (TNT-05), through any of their
   * roles: one given for every branch, or one given for this branch. Always {@code false} for a
   * user who is turned off or archived, and for an archived role.
   *
   * @param permission a key from the permission catalog, e.g. {@code sale.discount.override}
   */
  boolean mayActIn(UUID userId, UUID branchId, String permission);

  /**
   * The branches the user may use the permission in, for limiting a list to them (a branch manager
   * sees their branch's shifts); {@link BranchScope#NONE} when they don't hold it.
   */
  BranchScope branchScope(UUID userId, String permission);

  /**
   * How far the user may go alone in the branch (AUTZ-05): the most generous limits of the roles
   * they hold there, through a role given for every branch or for this one. {@link
   * RoleLimits#STRICTEST} for a user who holds none, is turned off or is archived.
   */
  RoleLimits limitsIn(UUID userId, UUID branchId);
}
