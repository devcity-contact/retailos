package com.devcity.retailos.catalog.events;

import com.devcity.retailos.platform.event.DomainEvent;
import java.time.Instant;
import java.util.UUID;

/**
 * An SKU (variant) was made, or its code, label, weighing, reorder level or archived state changed
 * (CATL-09, ../Doc/modules.html#events). SKUs are archived, never deleted, so this always means
 * "the SKU now looks like version {@code version}".
 *
 * @param skuId the SKU
 * @param productId the product it belongs to; it never changes
 * @param version the SKU's version after the change
 */
public record SkuChanged(
    UUID eventId, Instant occurredAt, UUID tenantId, UUID skuId, UUID productId, long version)
    implements DomainEvent {}
