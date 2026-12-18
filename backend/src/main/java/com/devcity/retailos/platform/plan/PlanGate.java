package com.devcity.retailos.platform.plan;

/**
 * Asks whether the current shop's plan includes a feature (BIZ-06), for a module that Tenancy
 * depends on and so can't call {@code TenancyApi}: Tenancy implements it. Every other module calls
 * {@code TenancyApi.requireFeature} instead.
 */
public interface PlanGate {

  /**
   * Checks the current shop's plan includes the feature.
   *
   * @param feature a {@code com.devcity.retailos.tenancy.PlanFeature} name, e.g. {@code
   *     AUDIT_VIEWER}
   * @throws com.devcity.retailos.platform.error.DomainException {@code 403 PLAN-001} when it
   *     doesn't
   * @throws IllegalArgumentException for a name that isn't a feature
   */
  void requireFeature(String feature);
}
