/**
 * Plan checks for the modules Tenancy itself depends on (BIZ-06). The plan catalog and its checks
 * belong to Tenancy, and most modules ask {@code TenancyApi}; a module Tenancy depends on, such as
 * Audit, can't without a cycle, so it asks {@link com.devcity.retailos.platform.plan.PlanGate},
 * which Tenancy implements.
 */
package com.devcity.retailos.platform.plan;
