package com.devcity.retailos.tenancy;

/**
 * Where a shop's account stands (dd:tenant.status). Only {@link #SUSPENDED} stops its requests
 * (TNT-04): a LOCKED shop's admin app is read-only and its registers can't open a shift, but those
 * checks belong to the actions they limit.
 */
public enum TenantStatus {
  /** Trying RetailOS until {@code paid_until}. */
  TRIAL,
  /** Paid up. */
  ACTIVE,
  /** Payment late: 14 days of grace after {@code paid_until}; everything still works. */
  GRACE,
  /** After the grace period: read-only admin, no new shifts. */
  LOCKED,
  /** Stopped by DevCity support: every request gets {@code TEN-001}. */
  SUSPENDED
}
