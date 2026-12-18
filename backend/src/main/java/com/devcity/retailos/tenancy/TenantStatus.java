package com.devcity.retailos.tenancy;

/**
 * Where a shop's account stands (dd:tenant.status). {@link #SUSPENDED} stops every request
 * (TNT-04); {@link #LOCKED} stops every change but signing in, register sync and device tokens,
 * with {@code TEN-002}, and a register opening a shift (BIZ-07). A job moves TRIAL, ACTIVE, GRACE
 * and LOCKED by {@code paid_until}.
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
