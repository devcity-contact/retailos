package com.devcity.retailos.tenancy.internal.service;

import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.plan.PlanGate;
import com.devcity.retailos.tenancy.PlanFeature;
import com.devcity.retailos.tenancy.PlanLimit;
import com.devcity.retailos.tenancy.RegisterSummary;
import com.devcity.retailos.tenancy.TenancyApi;
import com.devcity.retailos.tenancy.TenancyError;
import com.devcity.retailos.tenancy.TenantStatus;
import com.devcity.retailos.tenancy.internal.repository.TenantRepository;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The current shop's status and modules (TNT-04), read under row-level security. */
@Service
@Transactional(readOnly = true)
public class TenancyService implements TenancyApi, PlanGate {

  private final TenantRepository tenants;
  private final PlanService plans;

  public TenancyService(TenantRepository tenants, PlanService plans) {
    this.tenants = tenants;
    this.plans = plans;
  }

  @Override
  public Optional<TenantStatus> status() {
    return tenants.status().map(TenantStatus::valueOf);
  }

  @Override
  public void requireCanOpenShift() {
    if (status().orElse(null) == TenantStatus.LOCKED) {
      throw new DomainException(TenancyError.TENANT_LOCKED);
    }
  }

  @Override
  public Optional<String> name() {
    return tenants.name();
  }

  @Override
  public boolean moduleEnabled(String moduleKey) {
    return tenants.enabledModules().contains(moduleKey);
  }

  @Override
  public Set<String> enabledModules() {
    return Set.copyOf(new LinkedHashSet<>(tenants.enabledModules()));
  }

  @Override
  @Transactional
  public void requireRoomFor(PlanLimit limit) {
    plans.requireRoomFor(limit);
  }

  @Override
  public void requireFeature(PlanFeature feature) {
    plans.requireFeature(feature);
  }

  @Override
  public void requireFeature(String feature) {
    plans.requireFeature(PlanFeature.valueOf(feature));
  }

  @Override
  public boolean branchOpen(UUID branchId) {
    return tenants.branchOpen(branchId);
  }

  @Override
  public Optional<UUID> activeRegisterBranch(UUID registerId) {
    return tenants.activeRegisterBranch(registerId);
  }

  @Override
  public Optional<RegisterSummary> activeRegister(UUID registerId) {
    return tenants.activeRegister(registerId);
  }

  @Override
  public java.util.List<RegisterSummary> activeRegisters() {
    return tenants.activeRegisters();
  }
}
