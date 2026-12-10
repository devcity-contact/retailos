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
 */
public interface DomainEvent {

  /**
   * Unique per event, from {@code Ids.newId()} when the event is created. Every delivery of the
   * event carries the same id, so it is the key a listener uses to apply the event only once.
   */
  UUID eventId();

  /** When the change happened, from {@code BusinessCalendar.now()} (UTC, INV-15). */
  Instant occurredAt();
}
