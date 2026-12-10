package com.devcity.archfixture.customers.internal.service;

import com.devcity.archfixture.sales.events.SaleVoided;
import org.springframework.context.event.EventListener;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Service;

/** Bad listeners of a domain event. */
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
}
