package com.devcity.archfixture.customers.internal.service;

import com.devcity.archfixture.sales.events.SaleVoided;
import org.springframework.context.event.EventListener;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** Bad listeners of a domain event, and a bad scheduled job. */
@Service
public class VisitStatsListener {

  /**
   * Bad (listeners-are-module-listeners): runs inside the publisher's transaction, never retried.
   */
  @EventListener
  public void onVoided(SaleVoided event) {}

  /** Bad (module-listeners-have-an-id): its stored events are keyed by the method's signature. */
  @ApplicationModuleListener
  public void countVoided(SaleVoided event) {}

  /** Bad (scheduled-jobs-are-locked): every instance would run it at the same time. */
  @Scheduled(cron = "0 0 2 * * *")
  public void recountNightly() {}
}
