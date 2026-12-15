package com.devcity.retailos.iam;

/**
 * Whether an approval a register recorded offline still holds when the fact it belongs to syncs
 * (AUTZ-06, ../Doc/security.html#rbac). A synced sale is a fact and is never refused for it
 * (INV-02): anything but {@link #HOLDS} is recorded as a warning for a manager to look at.
 */
public enum ApprovalReview {

  /** The approver is one of the shop's active people, with the permission in that branch. */
  HOLDS,

  /** Nobody of the shop has this id, or they are archived. */
  UNKNOWN_APPROVER,

  /** The approver is turned off. */
  APPROVER_TURNED_OFF,

  /** The approver doesn't hold the permission in that branch (now). */
  NOT_ALLOWED_THERE;

  public boolean holds() {
    return this == HOLDS;
  }
}
