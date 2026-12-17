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

  /**
   * A manager approves someone else's action on a register with their PIN, online (AUTZ-06): a
   * discount, refund or adjustment above that person's limits, a void, a no-sale. The service
   * asking records {@code approverId} with the action; the audit entry names both.
   *
   * @param deviceId the register the PIN was typed on: five wrong PINs in a row lock it for five
   *     minutes, for everyone (AUTN-16)
   * @param permission what the approver needs in the branch, e.g. {@code sale.discount.override}
   * @throws com.devcity.retailos.platform.error.TooManyRequestsException the register is locked
   * @throws com.devcity.retailos.platform.error.DomainException {@code 401 AUTH-010} for a wrong
   *     PIN, or an approver without one; {@code 403 AUTH-003} naming the permission if the approver
   *     doesn't hold it in the branch
   */
  void approve(UUID deviceId, UUID approverId, String pin, UUID branchId, Permission permission);

  /**
   * Whether an approval a register recorded offline holds, when its fact syncs (AUTZ-06). The
   * register checked the PIN against the hash it had; this checks the approver against the shop as
   * it is now. Never throws for the approval itself: a synced fact is accepted either way (INV-02).
   */
  ApprovalReview review(UUID approverId, UUID branchId, Permission permission);

  /**
   * A register's own access token (DEVC-04), once its device has proved itself with its key: the
   * Devices module checks the device and asks for the token.
   */
  DeviceToken deviceToken(UUID tenantId, UUID branchId, UUID deviceId);
}
