package com.devcity.retailos.catalog.events;

import com.devcity.retailos.platform.event.DomainEvent;
import java.time.Instant;
import java.util.UUID;

/**
 * A barcode was added to an SKU or removed from it (CATL-09, ../Doc/modules.html#events). A barcode
 * never changes in place: changing one is a removal and an addition. A removal is the only delete
 * in the catalog, so it carries the code as it was stored: a register drops the code from its own
 * look-up with no row left to read (a tombstone, {@code op = DELETE} in the sync change log).
 *
 * @param barcodeId the barcode
 * @param skuId the SKU it is (or was) on
 * @param productId that SKU's product
 * @param code the code as stored ({@code BarcodeFormat.check})
 * @param removed {@code true} when it was removed, {@code false} when it was added
 */
public record BarcodeChanged(
    UUID eventId,
    Instant occurredAt,
    UUID tenantId,
    UUID barcodeId,
    UUID skuId,
    UUID productId,
    String code,
    boolean removed)
    implements DomainEvent {}
