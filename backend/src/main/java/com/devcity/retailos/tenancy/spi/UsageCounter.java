package com.devcity.retailos.tenancy.spi;

import com.devcity.retailos.tenancy.PlanLimit;

/**
 * Counts what the current shop uses of one plan limit kept by another module, such as its users
 * (BIZ-06). Tenancy checks the limits, but the things counted belong to the modules that depend on
 * it: each implements this, so Tenancy never depends on them (INV-08).
 */
public interface UsageCounter {

  /** The limit this counts for, e.g. {@link PlanLimit#USERS}. */
  PlanLimit limit();

  /** How much of it the current shop uses now, in the caller's transaction. */
  long inUse();
}
