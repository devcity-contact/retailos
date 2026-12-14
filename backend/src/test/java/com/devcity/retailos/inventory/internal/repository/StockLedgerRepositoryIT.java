package com.devcity.retailos.inventory.internal.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devcity.retailos.IntegrationTest;
import com.devcity.retailos.inventory.internal.model.NewStockMovement;
import com.devcity.retailos.platform.money.Money;
import com.devcity.retailos.platform.money.Quantity;
import com.devcity.retailos.testdata.TestShop;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.EmptyResultDataAccessException;

/**
 * DB-12's JdbcClient example, as the application's database role: movements are appended with the
 * shop taken from the transaction and the batch's location and SKU copied on; the stock on hand is
 * their sum; and a movement for another shop's batch is refused (INV-01, INV-04, TNT-02).
 */
class StockLedgerRepositoryIT extends IntegrationTest {

  @Autowired StockLedgerRepository ledger;

  TestShop pharmacy;
  UUID pharmacyBatch;
  UUID storeKeeper;
  UUID grocersBatch;

  @BeforeEach
  void twoShops() {
    pharmacy = aShop("City Pharmacy & Mart");
    pharmacyBatch =
        pharmacy.batch(pharmacy.product("Paracetamol 500mg").create()).lot("B-1001").create();
    storeKeeper = pharmacy.user("Kumari Silva");
    TestShop grocer = aShop("Hill Grocers", "KDY01");
    grocersBatch = grocer.batch(grocer.product("Samba rice 5kg").create()).create();
  }

  @Test
  void movementsAddUpToTheStockOnHand() {
    Quantity onHand =
        asApp(
            pharmacy.tenant(),
            db -> {
              ledger.append(movement(pharmacyBatch, "RECEIPT", "100", null));
              ledger.append(movement(pharmacyBatch, "SALE", "-2.5", null));
              ledger.append(movement(pharmacyBatch, "ADJUST_OUT", "-1", "DAMAGED"));
              return ledger.onHand(pharmacyBatch);
            });

    assertThat(onHand).isEqualTo(Quantity.of("96.5"));
  }

  @Test
  void aMovementTakesItsShopFromTheTransactionAndItsPlaceFromTheBatch() {
    List<Map<String, Object>> rows =
        asApp(
            pharmacy.tenant(),
            db -> {
              ledger.append(movement(pharmacyBatch, "RECEIPT", "24", null));
              return db.sql(
                      "select m.tenant_id, m.location_id = b.location_id as same_location,"
                          + " m.sku_id = b.sku_id as same_sku"
                          + " from stock_movement m join batch b on b.id = m.batch_id")
                  .query()
                  .listOfRows();
            });

    assertThat(rows).hasSize(1);
    assertThat(rows.getFirst())
        .containsEntry("tenant_id", pharmacy.tenant())
        .containsEntry("same_location", true)
        .containsEntry("same_sku", true);
  }

  @Test
  void aMovementForAnotherShopsBatchIsRefused() {
    assertThatThrownBy(() ->
            asApp(
                pharmacy.tenant(),
                db -> {
                  ledger.append(movement(grocersBatch, "RECEIPT", "10", null));
                  return null;
                }))
        .isInstanceOf(EmptyResultDataAccessException.class)
        .hasMessageContaining("in this shop");
  }

  /** A movement of the batch, recorded by the pharmacy's store keeper. */
  NewStockMovement movement(UUID batch, String type, String qty, String reason) {
    return new NewStockMovement(
        batch,
        type,
        Quantity.of(qty),
        Money.of("42.5"),
        "TEST",
        UUID.randomUUID(),
        reason,
        Instant.parse("2026-12-14T09:00:00Z"),
        storeKeeper);
  }
}
