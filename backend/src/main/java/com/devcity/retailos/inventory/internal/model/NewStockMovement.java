package com.devcity.retailos.inventory.internal.model;

import com.devcity.retailos.platform.money.Money;
import com.devcity.retailos.platform.money.Quantity;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One change to a batch's stock, to be appended to the ledger (dd:stock_movement, INV-04).
 *
 * @param batchId the batch; its location and SKU are copied onto the movement
 * @param type RECEIPT, SALE, RETURN, ADJUST_IN, ADJUST_OUT, COUNT_CORRECTION …
 * @param qty signed, in the SKU's base unit: stock in positive, stock out negative
 * @param unitCost the cost per base unit at the time
 * @param refType the kind of document that caused it, e.g. SALE or GRN
 * @param refId that document
 * @param reasonCode why, required for an adjustment
 * @param occurredAt when it happened
 * @param recordedBy who recorded it
 */
public record NewStockMovement(
    UUID batchId,
    String type,
    Quantity qty,
    Money unitCost,
    String refType,
    UUID refId,
    String reasonCode,
    Instant occurredAt,
    UUID recordedBy) {

  public NewStockMovement {
    Objects.requireNonNull(batchId, "batchId");
    Objects.requireNonNull(type, "type");
    Objects.requireNonNull(qty, "qty");
    Objects.requireNonNull(unitCost, "unitCost");
    Objects.requireNonNull(refType, "refType");
    Objects.requireNonNull(refId, "refId");
    Objects.requireNonNull(occurredAt, "occurredAt");
    Objects.requireNonNull(recordedBy, "recordedBy");
  }
}
