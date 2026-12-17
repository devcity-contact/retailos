package com.devcity.retailos.tenancy.internal.service;

import com.devcity.retailos.platform.job.ActiveTenants;
import com.devcity.retailos.tenancy.internal.repository.TenantRepository;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The shops scheduled jobs run for (CORE-13), for {@code TenantJobRunner}: every one that isn't
 * suspended (TNT-04). Read with no shop set, before any shop's work starts.
 */
@Service
public class ActiveTenantList implements ActiveTenants {

  private final TenantRepository tenants;

  public ActiveTenantList(TenantRepository tenants) {
    this.tenants = tenants;
  }

  @Override
  @Transactional(readOnly = true)
  public List<UUID> ids() {
    return tenants.activeIds();
  }
}
