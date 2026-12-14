/**
 * Domain events through a transactional outbox (CORE-12, ADR-007, ../Doc/modules.html#events).
 *
 * <p>A module publishes a {@link com.devcity.retailos.platform.event.DomainEvent} with Spring's
 * {@code ApplicationEventPublisher} inside its transaction. Spring Modulith's event publication
 * registry writes one row per listener to {@code event_publication} in that same transaction, so
 * the event exists exactly when the change does: a rolled-back sale publishes nothing. After the
 * commit each listener runs on its own (virtual) thread, in its own transaction; its row is removed
 * in that transaction when it succeeds. A listener that fails leaves its row behind, and every row
 * left behind is handed to its listener again when the application starts. There is no broker.
 *
 * <h2>Writing a listener</h2>
 *
 * <pre>{@code
 * // customers/internal/service/VisitStatsListener.java
 * @ApplicationModuleListener(id = "customers.visit-stats")
 * void on(SaleCompleted event) {
 *   // The event's id is the key: a second delivery inserts nothing and changes nothing.
 *   boolean first = visits.recordOnce(event.eventId(), event.customerId(), event.total());
 *   if (first) {
 *     stats.addVisit(event.customerId(), event.total());
 *   }
 * }
 * }</pre>
 *
 * <ul>
 *   <li>The listener runs as the event's shop ({@code DomainEvent.tenantId()}, TNT-03): {@link
 *       com.devcity.retailos.platform.event.ListenerContext} puts it in the {@code RequestContext}
 *       before the listener's transaction starts, with the publisher's request and trace ids in the
 *       log lines when it runs right after the commit. Nothing in the listener sets the shop.
 *   <li>Use {@code @ApplicationModuleListener}, never a plain {@code @EventListener} or
 *       {@code @TransactionalEventListener}: only it runs after the commit, in its own transaction,
 *       with the delivery recorded. ArchUnit checks this ({@code listeners-are-module-listeners}).
 *   <li>Give it a stable {@code id}, {@code "<module>.<what it does>"}. The registry stores which
 *       listener still owes an event by this id; without one it is the method's signature, and
 *       renaming the method would strand the events it hasn't handled yet ({@code
 *       module-listeners-have-an-id}).
 *   <li>Make it idempotent. An event can arrive twice: after a restart while it was being handled,
 *       or when the listener did something outside the database (an e-mail, a call to the tax
 *       authority) and then failed. Write the effect keyed by {@code eventId()} ({@code insert ...
 *       on conflict do nothing}) or by the fact's own id, and do the rest only when that write
 *       added a row. Calls outside the database go last and send the event id as their idempotency
 *       key where the other side accepts one.
 *   <li>Throw to retry. An exception rolls the listener's transaction back and keeps the event for
 *       the next start; never catch and log it away.
 * </ul>
 *
 * <h2>Changing an event</h2>
 *
 * <p>Stored events are read back by the next release, so an event changes the way the API does
 * (INV-13): add fields, never rename or remove one, and never rename or move the record (its class
 * name is stored with it). A field the code doesn't know is ignored when an event is read back, so
 * rolling back a release doesn't strand the events the newer one stored.
 */
package com.devcity.retailos.platform.event;
