package com.devcity.retailos.tenancy.internal.model;

import java.time.LocalDate;

/**
 * The current shop's plan as stored (BIZ-06).
 *
 * @param plan LITE, STARTER, BUSINESS or ENTERPRISE: paid for, or picked for after the trial
 * @param status TRIAL, ACTIVE, GRACE, LOCKED or SUSPENDED
 * @param paidUntil the end of the trial or of the paid period; absent if not set
 * @param extraRegisters registers bought on top of those the plan includes
 */
public record PlanState(String plan, String status, LocalDate paidUntil, int extraRegisters) {

  /** The plan whose limits and features apply now: Business while on trial (plans.html#billing). */
  public Plan effective() {
    return "TRIAL".equals(status) ? Plan.BUSINESS : Plan.valueOf(plan);
  }
}
