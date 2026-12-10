package com.devcity.retailos.platform.job;

import java.util.List;
import java.util.UUID;

/**
 * The shops a job runs for: every tenant that isn't suspended. The Tenancy module provides it (TNT
 * tasks); until then there are no shops, and {@link TenantJobRunner} runs a job for none.
 */
public interface ActiveTenants {

  /** The tenant ids, in a stable order. */
  List<UUID> ids();
}
