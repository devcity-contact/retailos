package com.devcity.retailos.tenancy.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.platform.error.CommonError;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.tenancy.internal.model.IndustryModule;
import com.devcity.retailos.tenancy.internal.repository.TenantRepository;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Switching the current shop's industry modules on and off, from screen A-80 (BIZ-05). Extensions
 * check the switch before showing their screens or applying their rules (TNT-04).
 */
@Service
public class IndustryModuleService {

  private final TenantRepository tenants;
  private final PlanService plans;
  private final AuditApi audit;

  public IndustryModuleService(TenantRepository tenants, PlanService plans, AuditApi audit) {
    this.tenants = tenants;
    this.plans = plans;
    this.audit = audit;
  }

  /**
   * Switches the module on or off for the current shop, audited when that changes it. Saving the
   * state it already has changes nothing and records nothing.
   *
   * @return whether the module is now on
   * @throws DomainException {@code 404 REQ-001} without a shop; {@code 403 PLAN-001} switching one
   *     on, on a plan without industry modules (Lite). Switching one off is always allowed.
   */
  @Transactional
  public boolean change(UUID by, IndustryModule module, boolean enabled) {
    UUID shop =
        tenants.profile().orElseThrow(() -> new DomainException(CommonError.NOT_FOUND)).id();
    boolean was = tenants.enabledModules().contains(module.name());
    if (enabled && !was) {
      plans.requireModules();
    }
    if (was != enabled && tenants.switchModule(module.name(), enabled, by)) {
      audit.record(
          AuditEntry.of(
                  enabled ? "tenant.module_enabled" : "tenant.module_disabled", "tenant", shop)
              .before(state(module, was))
              .after(state(module, enabled)));
    }
    return enabled;
  }

  private static Map<String, Object> state(IndustryModule module, boolean enabled) {
    Map<String, Object> state = new LinkedHashMap<>();
    state.put("module", module.name());
    state.put("enabled", enabled);
    return state;
  }
}
