package com.devcity.retailos.devices.internal.service;

import com.devcity.retailos.devices.internal.repository.HeartbeatRepository;
import com.devcity.retailos.platform.job.TenantJobRunner;
import com.devcity.retailos.platform.time.BusinessCalendar;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Deletes heartbeats older than {@link #KEPT} every night (DEVC-07): a register sends one every
 * minute or so, and only recent ones help support. The device row keeps the last contact.
 */
@Component
public class HeartbeatCleanupJob {

  static final String NAME = "devices.heartbeat-cleanup";

  /** How long heartbeats are kept. */
  public static final Duration KEPT = Duration.ofDays(7);

  private static final Logger log = LoggerFactory.getLogger(HeartbeatCleanupJob.class);

  private final TenantJobRunner jobs;
  private final HeartbeatRepository heartbeats;
  private final BusinessCalendar calendar;

  public HeartbeatCleanupJob(
      TenantJobRunner jobs, HeartbeatRepository heartbeats, BusinessCalendar calendar) {
    this.jobs = jobs;
    this.heartbeats = heartbeats;
    this.calendar = calendar;
  }

  @Scheduled(cron = "${retailos.jobs.heartbeat-cleanup.cron:0 15 3 * * *}", zone = "Asia/Colombo")
  @SchedulerLock(name = NAME, lockAtMostFor = "PT1H")
  void run() {
    cleanUp();
  }

  /**
   * Deletes every active shop's heartbeats older than {@link #KEPT}.
   *
   * @return how many
   */
  public int cleanUp() {
    Instant before = calendar.now().minus(KEPT);
    AtomicInteger deleted = new AtomicInteger();
    jobs.forEachTenant(NAME, tenantId -> deleted.addAndGet(heartbeats.deleteBefore(before)));
    log.info("Deleted {} heartbeats from before {}", deleted.get(), before);
    return deleted.get();
  }
}
