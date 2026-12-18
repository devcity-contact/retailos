package com.devcity.retailos.tenancy.internal.model;

import com.devcity.retailos.tenancy.TenantStatus;
import java.time.LocalDate;

/**
 * The trial and late-payment rules (BIZ-07, ../Doc/plans.html#billing): a 30-day trial, then after
 * {@code paid_until} 14 days of grace with a banner, then the shop is locked: read-only, and its
 * registers can't open a new shift.
 */
public final class Billing {

  /** How long a new shop's trial lasts. */
  public static final int TRIAL_DAYS = 30;

  /** How long everything still works after {@code paid_until}. */
  public static final int GRACE_DAYS = 14;

  private Billing() {}

  /** When a shop that signs up today ends its trial. */
  public static LocalDate trialEnd(LocalDate signedUp) {
    return signedUp.plusDays(TRIAL_DAYS);
  }

  /** The last day of grace after {@code paidUntil}. */
  public static LocalDate graceEnd(LocalDate paidUntil) {
    return paidUntil.plusDays(GRACE_DAYS);
  }

  /**
   * The status a shop should have on {@code today}, by its {@code paid_until}: until then it keeps
   * its own (and a shop in grace or locked is paid up again), for 14 days after it is in grace, and
   * then locked. A suspended shop, or one without a {@code paid_until}, stays as it is.
   */
  public static TenantStatus statusOn(TenantStatus status, LocalDate paidUntil, LocalDate today) {
    if (status == TenantStatus.SUSPENDED || paidUntil == null) {
      return status;
    }
    if (!today.isAfter(paidUntil)) {
      return status == TenantStatus.GRACE || status == TenantStatus.LOCKED
          ? TenantStatus.ACTIVE
          : status;
    }
    return today.isAfter(graceEnd(paidUntil)) ? TenantStatus.LOCKED : TenantStatus.GRACE;
  }
}
