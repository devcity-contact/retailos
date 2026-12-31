package com.devcity.retailos.catalog.events;

import com.devcity.retailos.platform.event.DomainEvent;
import java.time.Instant;
import java.util.UUID;

/**
 * A product was made, or its details, archived state or image changed (CATL-09,
 * ../Doc/modules.html#events). Products are archived, never deleted, so this always means "the
 * product now looks like version {@code version}": a listener reads it through the catalog when it
 * needs the values, and skips an event older than what it already has.
 *
 * @param productId the product
 * @param version the product's version after the change (its {@code ETag})
 */
public record ProductChanged(
    UUID eventId, Instant occurredAt, UUID tenantId, UUID productId, long version)
    implements DomainEvent {}
