package com.devcity.retailos.audit.internal.service;

import com.devcity.retailos.audit.internal.repository.AuditLogRepository;
import com.devcity.retailos.platform.job.TenantJobRunner;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Checks every shop's audit chain each night (AUDT-05, INV-09, ../Doc/security.html#audit): each
 * entry's hash against its own fields, and its link to the one before. A break means an entry was
 * changed or removed outside the application, which may only add and read entries.
 *
 * <p>A break is logged at ERROR with the shop and the entry's {@code seq}, never the entry itself,
 * and the gauge {@code audit.chain.breaks} ({@code audit_chain_breaks}) holds how many the last run
 * found, for the Critical alert on ../Doc/operations.html#metrics. Each shop is checked in its own
 * transaction under row-level security ({@link TenantJobRunner}); a shop that can't be checked is
 * logged and the others go ahead.
 */
@Component
public class AuditChainJob {

  static final String NAME = "audit.chain-check";

  /** Breaks listed per shop in the log; more are counted, not listed. */
  static final int LISTED = 20;

  private static final Logger log = LoggerFactory.getLogger(AuditChainJob.class);

  private final TenantJobRunner jobs;
  private final AuditLogRepository entries;
  private final AtomicInteger breaks = new AtomicInteger();

  public AuditChainJob(TenantJobRunner jobs, AuditLogRepository entries, MeterRegistry meters) {
    this.jobs = jobs;
    this.entries = entries;
    Gauge.builder("audit.chain.breaks", breaks, AtomicInteger::get)
        .description("Broken audit chain entries the last nightly check found (AUDT-05)")
        .register(meters);
  }

  @Scheduled(cron = "${retailos.jobs.audit-chain.cron:0 45 2 * * *}", zone = "Asia/Colombo")
  @SchedulerLock(name = NAME, lockAtMostFor = "PT2H")
  void run() {
    check();
  }

  /**
   * Checks every active shop's chain.
   *
   * @return how many broken entries it found, at most {@value #LISTED} per shop listed
   */
  public int check() {
    AtomicInteger found = new AtomicInteger();
    jobs.forEachTenant(
        NAME,
        tenantId -> {
          List<Long> broken = entries.chainBreaks(LISTED + 1);
          if (!broken.isEmpty()) {
            found.addAndGet(broken.size());
            report(tenantId, broken);
          }
        });
    breaks.set(found.get());
    return found.get();
  }

  private static void report(UUID tenantId, List<Long> broken) {
    log.error(
        "The audit chain of tenant {} is broken at seq {}{}: an entry was changed or removed",
        tenantId,
        broken.subList(0, Math.min(broken.size(), LISTED)),
        broken.size() > LISTED ? " and more" : "");
  }
}
