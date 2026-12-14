package com.devcity.retailos.inventory.internal.repository;

import com.devcity.retailos.inventory.internal.model.NewStockMovement;
import com.devcity.retailos.platform.money.Quantity;
import java.math.BigDecimal;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The stock ledger (dd:stock_movement). DB-12's example of a {@code JdbcClient} repository for
 * facts: rows are only ever inserted (INV-04), with exact SQL, and read back with sums.
 *
 * <p>{@code tenant_id} comes from the transaction, not from the caller, and the batch is found
 * under row-level security, so a movement can only be written for a batch of the shop the
 * transaction is set to (TNT-02, INV-01).
 */
@Repository
public class StockLedgerRepository {

  private final JdbcClient jdbc;

  public StockLedgerRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Appends one movement, copying the batch's location and SKU onto it.
   *
   * @throws EmptyResultDataAccessException if the batch isn't one of the current shop's: a Spring
   *     data-access exception, which the repository's exception translation leaves as it is
   */
  public void append(NewStockMovement movement) {
    int added =
        jdbc.sql(
                """
                insert into stock_movement (tenant_id, batch_id, location_id, sku_id, type, qty,
                                            unit_cost, ref_type, ref_id, reason_code, occurred_at,
                                            created_by)
                select nullif(current_setting('app.tenant_id', true), '')::uuid,
                       b.id, b.location_id, b.sku_id, :type, :qty, :unitCost, :refType, :refId,
                       :reasonCode, :occurredAt, :recordedBy
                  from batch b
                 where b.id = :batchId
                """)
            .param("batchId", movement.batchId())
            .param("type", movement.type())
            .param("qty", movement.qty().value())
            .param("unitCost", movement.unitCost().amount())
            .param("refType", movement.refType())
            .param("refId", movement.refId())
            .param("reasonCode", movement.reasonCode(), Types.VARCHAR)
            .param("occurredAt", OffsetDateTime.ofInstant(movement.occurredAt(), ZoneOffset.UTC))
            .param("recordedBy", movement.recordedBy())
            .update();
    if (added != 1) {
      throw new EmptyResultDataAccessException(
          "No batch " + movement.batchId() + " in this shop", 1);
    }
  }

  /**
   * The batch's stock on hand: the sum of its movements, in base units. Can be below zero (BR-05).
   */
  public Quantity onHand(UUID batchId) {
    return Quantity.of(
        jdbc.sql("select coalesce(sum(qty), 0) from stock_movement where batch_id = :batchId")
            .param("batchId", batchId)
            .query(BigDecimal.class)
            .single());
  }
}
