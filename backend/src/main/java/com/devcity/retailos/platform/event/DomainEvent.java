package com.devcity.retailos.platform.event;

import java.time.Instant;
import java.util.UUID;

/**
 * A fact one module tells the others about, such as {@code SaleCompleted} (CORE-12,
 * ../Doc/modules.html#events). Every record in a module's {@code events} package implements it.
 *
 * <p>The event is stored with the publisher's transaction and handed to each listener until the
 * listener succeeds, so a listener can see the same event more than once. {@link #eventId()} is
 * what makes that safe: the listener writes its effect keyed by the id, and skips an id it has
 * already handled (see {@link com.devcity.retailos.platform.event package docs}).
 *
 * <p>An event carries its shop ({@link #tenantId()}, TNT-03): a listener runs on another thread,
 * often long after the request, and gets its shop from the event, never from the thread.
 */
public interface DomainEvent {

  /**
   * Unique per event, from {@code Ids.newId()} when the event is created. Every delivery of the
   * event carries the same id, so it is the key a listener uses to apply the event only once.
   */
  UUID eventId();

  /** When the change happened, from {@code BusinessCalendar.now()} (UTC, INV-15). */
  Instant occurredAt();

  /**
   * The shop the change happened in, from the publisher's {@code RequestContext} (TNT-03). Every
   * listener of the event runs as this shop: its transaction sets it for row-level security before
   * any data is touched. {@code null} only for an event about no single shop; its listeners then
   * see no shop's rows.
   */
  UUID tenantId();
}
