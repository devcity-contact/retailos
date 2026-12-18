package com.devcity.retailos.tenancy;

/**
 * What a plan limits (BIZ-06, ../Doc/plans.html): over a limit nothing stops working, but nothing
 * new can be added ({@code 403 PLAN-001}).
 */
public enum PlanLimit {
  /** Branches that aren't archived. */
  BRANCHES,
  /** Active registers: the plan's included ones in each branch, plus the extra ones bought. */
  REGISTERS,
  /** People whose accounts are on. */
  USERS,
  /** Products that aren't archived (CATL-03). */
  PRODUCTS
}
