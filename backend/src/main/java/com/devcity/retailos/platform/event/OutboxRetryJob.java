package com.devcity.retailos.platform.event;

import java.time.Duration;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Hands failed events to their listeners again while the application runs (CORE-12, CORE-13), not
 * only when it starts. An event is tried again once its last try is older than {@code
 * retailos.jobs.outbox-retry.min-age}, so a listener that keeps failing is tried every few minutes,
 * not in a tight loop. An event lost by an instance that stopped is marked failed after {@code
 * spring.modulith.events.staleness.*} and then retried here too.
 */
@Component
class OutboxRetryJob {

  static final String NAME = "platform.outbox-retry";

  private final FailedEventPublications failed;
  private final Duration minAge;

  OutboxRetryJob(
      FailedEventPublications failed,
      @Value("${retailos.jobs.outbox-retry.min-age:PT5M}") Duration minAge) {
    this.failed = failed;
    this.minAge = minAge;
  }

  @Scheduled(
      initialDelayString = "${retailos.jobs.outbox-retry.every:PT5M}",
      fixedDelayString = "${retailos.jobs.outbox-retry.every:PT5M}")
  @SchedulerLock(name = NAME, lockAtMostFor = "PT10M")
  void retryFailed() {
    failed.resubmit(ResubmissionOptions.defaults().withMinAge(minAge));
  }
}
