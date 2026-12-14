package com.devcity.retailos.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devcity.retailos.IntegrationTest;
import com.devcity.retailos.testdata.TestProduct;
import com.devcity.retailos.testdata.TestShop;
import java.math.BigDecimal;
import java.sql.Types;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;

/**
 * DB-06: the inventory tables of V3__inventory.sql. All 10 exist; the movement ledger is
 * append-only for the application and its quantities have the sign their type says (INV-04); a lot
 * is one batch per location, batch-tracked or not (INV-14); a balance can go below zero (BR-05); a
 * posted delivery has the supplier's invoice number, and the same invoice is posted once; and a
 * shop sees only its own batches (INV-01).
 *
 * <p>Rows are written as the owner; the application's view runs as retailos_app with the tenant
 * set, in a transaction that is rolled back.
 */
class InventorySchemaIT extends IntegrationTest {

  static final List<String> TABLES =
      List.of(
          "supplier",
          "stock_location",
          "batch",
          "goods_receipt",
          "goods_receipt_line",
          "stock_movement",
          "stock_balance",
          "stock_exception",
          "stock_count",
          "stock_count_line");

  TestShop pharmacy;
  TestShop grocer;
  TestProduct paracetamol;
  TestProduct rice;
  UUID storeKeeper;

  @BeforeEach
  void twoShops() {
    pharmacy = aShop("City Pharmacy & Mart");
    grocer = aShop("Hill Grocers", "KDY01");
    paracetamol = pharmacy.product("Paracetamol 500mg").batchTracked().create();
    rice = grocer.product("Samba rice 5kg").create();
    storeKeeper = pharmacy.user("Kumari Silva");
  }

  @Test
  void createsTheTenInventoryTables() {
    assertThat(
            jdbc.sql(
                    "select table_name from information_schema.tables"
                        + " where table_schema = 'public' and table_name in (:names)")
                .param("names", TABLES)
                .query(String.class)
                .list())
        .containsExactlyInAnyOrderElementsOf(TABLES);
  }

  @Test
  void aMovementHasTheSignItsTypeSays() {
    UUID batch =
        pharmacy.batch(paracetamol).lot("B-1001").expires(LocalDate.of(2027, 6, 30)).create();

    move(batch, "RECEIPT", "100");
    move(batch, "SALE", "-2");
    move(batch, "COUNT_CORRECTION", "-1");

    assertThatThrownBy(() -> move(batch, "SALE", "2"))
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("stock_movement_check");
    assertThatThrownBy(() -> move(batch, "RECEIPT", "-5"))
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("stock_movement_check");
    assertThatThrownBy(() -> move(batch, "COUNT_CORRECTION", "0"))
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("stock_movement_qty_check");
  }

  @Test
  void theApplicationAddsMovementsButNeverChangesThem() {
    UUID batch =
        pharmacy.batch(paracetamol).lot("B-2002").expires(LocalDate.of(2027, 1, 31)).create();

    Integer added = asApp(pharmacy.tenant(), db -> move(batch, "RECEIPT", "24"));

    assertThat(added).isEqualTo(1);
    assertThatThrownBy(() ->
            asApp(pharmacy.tenant(), db -> db.sql("update stock_movement set qty = 1").update()))
        .rootCause()
        .hasMessageContaining("permission denied for table stock_movement");
    assertThatThrownBy(
            () -> asApp(pharmacy.tenant(), db -> db.sql("delete from stock_movement").update()))
        .rootCause()
        .hasMessageContaining("permission denied for table stock_movement");
  }

  @Test
  void aLotIsOneBatchPerLocationTrackedOrNot() {
    pharmacy.batch(paracetamol).lot("B-3003").expires(LocalDate.of(2027, 3, 31)).create();
    pharmacy.batch(paracetamol).create();

    assertThatThrownBy(() ->
            pharmacy.batch(paracetamol).lot("B-3003").expires(LocalDate.of(2027, 3, 31)).create())
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("duplicate key");
    assertThatThrownBy(() -> pharmacy.batch(paracetamol).create())
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("duplicate key");
  }

  @Test
  void aBalanceCanGoBelowZero() {
    UUID batch = pharmacy.batch(paracetamol).lot("B-4004").create();

    jdbc.sql(
            "insert into stock_balance (tenant_id, batch_id, sku_id, location_id, on_hand)"
                + " values (:t, :b, :sku, :loc, -3)")
        .param("t", pharmacy.tenant())
        .param("b", batch)
        .param("sku", paracetamol.sku())
        .param("loc", pharmacy.location())
        .update();

    assertThat(
            jdbc.sql("select on_hand from stock_balance where batch_id = :b")
                .param("b", batch)
                .query(BigDecimal.class)
                .single())
        .isEqualByComparingTo("-3");
  }

  @Test
  void aPostedDeliveryHasItsInvoiceNumberAndIsPostedOnce() {
    UUID hemas = pharmacy.supplier("Hemas Pharma");

    assertThatThrownBy(() -> delivery(hemas, null, "POSTED"))
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("goods_receipt_check");

    delivery(hemas, "INV-5501", "DRAFT");
    delivery(hemas, "INV-5501", "POSTED");
    assertThatThrownBy(() -> delivery(hemas, "INV-5501", "POSTED"))
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("goods_receipt_invoice_posted_once");
  }

  @Test
  void aShopSeesOnlyItsOwnBatches() {
    UUID mine = pharmacy.batch(paracetamol).lot("B-6006").create();
    grocer.batch(rice).lot("B-6006").create();

    List<UUID> visible =
        asApp(pharmacy.tenant(), db -> db.sql("select id from batch").query(UUID.class).list());

    assertThat(visible).containsExactly(mine);
  }

  @Test
  void aBatchCannotSitInAnotherShopsLocation() {
    assertThatThrownBy(() ->
            jdbc.sql(
                    "insert into batch (tenant_id, sku_id, location_id, unit_cost)"
                        + " values (:t, :sku, :otherShopsLocation, 10)")
                .param("t", pharmacy.tenant())
                .param("sku", paracetamol.sku())
                .param("otherShopsLocation", grocer.location())
                .update())
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("batch_tenant_id_location_id_fkey");
  }

  // ---- Helpers: what each test is about, in the pharmacy ----------------------------------------

  /** A movement of a pharmacy batch, recorded by the store keeper, in the current role. */
  int move(UUID batch, String type, String qty) {
    return jdbc.sql(
            "insert into stock_movement (tenant_id, batch_id, location_id, sku_id, type, qty,"
                + " unit_cost, ref_type, ref_id, occurred_at, created_by)"
                + " values (:t, :b, :loc, :sku, :type, :qty, 42.5, 'TEST', :ref, :at, :by)")
        .param("t", pharmacy.tenant())
        .param("b", batch)
        .param("loc", pharmacy.location())
        .param("sku", paracetamol.sku())
        .param("type", type)
        .param("qty", new BigDecimal(qty))
        .param("ref", UUID.randomUUID())
        .param("at", OffsetDateTime.now(ZoneOffset.UTC))
        .param("by", storeKeeper)
        .update();
  }

  /** A delivery from the supplier to the pharmacy, posted by the store keeper when POSTED. */
  void delivery(UUID supplier, String invoiceNo, String status) {
    jdbc.sql(
            "insert into goods_receipt (tenant_id, supplier_id, branch_id, supplier_invoice_no,"
                + " status, posted_at, posted_by) values (:t, :s, :b, :inv, :status,"
                + " case when :status = 'POSTED' then now() end,"
                + " case when :status = 'POSTED' then :by end)")
        .param("t", pharmacy.tenant())
        .param("s", supplier)
        .param("b", pharmacy.branch())
        .param("inv", invoiceNo, Types.VARCHAR)
        .param("status", status)
        .param("by", storeKeeper)
        .update();
  }
}
