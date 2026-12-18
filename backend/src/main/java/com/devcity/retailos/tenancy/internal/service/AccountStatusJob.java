package com.devcity.retailos.tenancy.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.platform.job.TenantJobRunner;
import com.devcity.retailos.platform.time.BusinessCalendar;
import com.devcity.retailos.tenancy.TenantStatus;
import com.devcity.retailos.tenancy.internal.model.Billing;
import com.devcity.retailos.tenancy.internal.model.PlanState;
import com.devcity.retailos.tenancy.internal.repository.TenantRepository;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Moves each shop's status by its {@code paid_until} (BIZ-07, ../Doc/plans.html#billing): into
 * grace the day after, locked after 14 days of grace, and back to active once support moves {@code
 * paid_until} past today. Every hour, so each shop changes soon after midnight in its own time
 * zone. Each change is audited; suspended shops are left alone.
 */
@Component
public class AccountStatusJob {

  static final String NAME = "tenancy.account-status";

  private static final Logger log = LoggerFactory.getLogger(AccountStatusJob.class);

  private final TenantJobRunner jobs;
  private final TenantRepository tenants;
  private final BusinessCalendar calendar;
  private final AuditApi audit;

  public AccountStatusJob(
      TenantJobRunner jobs, TenantRepository tenants, BusinessCalendar calendar, AuditApi audit) {
    this.jobs = jobs;
    this.tenants = tenants;
    this.calendar = calendar;
    this.audit = audit;
  }

  @Scheduled(cron = "${retailos.jobs.account-status.cron:0 5 * * * *}", zone = "Asia/Colombo")
  @SchedulerLock(name = NAME, lockAtMostFor = "PT30M")
  void run() {
    update();
  }

  /** Brings every active shop's status up to date. */
  public TenantJobRunner.JobRun update() {
    return jobs.forEachTenant(NAME, this::updateCurrent);
  }

  /** The shop the job's transaction is set to. */
  private void updateCurrent(UUID tenantId) {
    PlanState state = tenants.planState(true).orElse(null);
    if (state == null) {
      return;
    }
    TenantStatus was = TenantStatus.valueOf(state.status());
    TenantStatus now = Billing.statusOn(was, state.paidUntil(), today());
    if (now != was && tenants.changeStatus(was.name(), now.name())) {
      audit.record(
          AuditEntry.of("tenant.status_changed", "tenant", tenantId)
              .before(state(was, state.paidUntil()))
              .after(state(now, state.paidUntil())));
      log.info("Tenant {} went from {} to {}", tenantId, was, now);
    }
  }

  /** Today in the shop's own time zone, or the business one if it can't be read. */
  private LocalDate today() {
    ZoneId zone = calendar.zone();
    try {
      zone = tenants.timeZone().map(ZoneId::of).orElse(zone);
    } catch (DateTimeException e) {
      log.warn("The tenant's time zone isn't one Java knows; using {}", zone);
    }
    return calendar.inZone(zone).today();
  }

  private static Map<String, Object> state(TenantStatus status, LocalDate paidUntil) {
    Map<String, Object> state = new LinkedHashMap<>();
    state.put("status", status.name());
    state.put("paidUntil", paidUntil.toString());
    return state;
  }
}
