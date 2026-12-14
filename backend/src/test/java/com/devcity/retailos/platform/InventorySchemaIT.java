package com.devcity.retailos.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.sql.Types;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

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
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Testcontainers
class InventorySchemaIT {

  @Container @ServiceConnection
  static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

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

  @Autowired JdbcClient jdbc;

  @Autowired PlatformTransactionManager transactionManager;

  /** One shop with a branch, a location, an SKU, a supplier and a person to record the work. */
  record Shop(UUID tenant, UUID branch, UUID location, UUID sku, UUID supplier, UUID user) {}

  Shop shopA;
  Shop shopB;

  @BeforeEach
  void twoShops() {
    shopA = shop("City Pharmacy & Mart");
    shopB = shop("Hill Grocers");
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
    UUID batch = batch(shopA, "B-1001", LocalDate.of(2027, 6, 30));

    move(shopA, batch, "RECEIPT", "100");
    move(shopA, batch, "SALE", "-2");
    move(shopA, batch, "COUNT_CORRECTION", "-1");

    assertThatThrownBy(() -> move(shopA, batch, "SALE", "2"))
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("stock_movement_check");
    assertThatThrownBy(() -> move(shopA, batch, "RECEIPT", "-5"))
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("stock_movement_check");
    assertThatThrownBy(() -> move(shopA, batch, "COUNT_CORRECTION", "0"))
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("stock_movement_qty_check");
  }

  @Test
  void theApplicationAddsMovementsButNeverChangesThem() {
    UUID batch = batch(shopA, "B-2002", LocalDate.of(2027, 1, 31));

    Integer added = asApp(shopA, db -> moveWith(db, shopA, batch, "RECEIPT", "24"));

    assertThat(added).isEqualTo(1);
    assertThatThrownBy(
            () -> asApp(shopA, db -> db.sql("update stock_movement set qty = 1").update()))
        .rootCause()
        .hasMessageContaining("permission denied for table stock_movement");
    assertThatThrownBy(() -> asApp(shopA, db -> db.sql("delete from stock_movement").update()))
        .rootCause()
        .hasMessageContaining("permission denied for table stock_movement");
  }

  @Test
  void aLotIsOneBatchPerLocationTrackedOrNot() {
    batch(shopA, "B-3003", LocalDate.of(2027, 3, 31));
    batch(shopA, null, null);

    assertThatThrownBy(() -> batch(shopA, "B-3003", LocalDate.of(2027, 3, 31)))
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("duplicate key");
    assertThatThrownBy(() -> batch(shopA, null, null))
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("duplicate key");
  }

  @Test
  void aBalanceCanGoBelowZero() {
    UUID batch = batch(shopA, "B-4004", null);

    jdbc.sql(
            "insert into stock_balance (tenant_id, batch_id, sku_id, location_id, on_hand)"
                + " values (:t, :b, :sku, :loc, -3)")
        .param("t", shopA.tenant())
        .param("b", batch)
        .param("sku", shopA.sku())
        .param("loc", shopA.location())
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
    assertThatThrownBy(() -> receipt(shopA, null, "POSTED"))
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("goods_receipt_check");

    receipt(shopA, "INV-5501", "DRAFT");
    receipt(shopA, "INV-5501", "POSTED");
    assertThatThrownBy(() -> receipt(shopA, "INV-5501", "POSTED"))
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("goods_receipt_invoice_posted_once");
  }

  @Test
  void aShopSeesOnlyItsOwnBatches() {
    UUID mine = batch(shopA, "B-6006", null);
    batch(shopB, "B-6006", null);

    List<UUID> visible =
        asApp(shopA, db -> db.sql("select id from batch").query(UUID.class).list());

    assertThat(visible).containsExactly(mine);
  }

  @Test
  void aBatchCannotSitInAnotherShopsLocation() {
    assertThatThrownBy(() ->
            jdbc.sql(
                    "insert into batch (tenant_id, sku_id, location_id, unit_cost)"
                        + " values (:t, :sku, :otherShopsLocation, 10)")
                .param("t", shopA.tenant())
                .param("sku", shopA.sku())
                .param("otherShopsLocation", shopB.location())
                .update())
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("batch_tenant_id_location_id_fkey");
  }

  // ---- Helpers: rows written as the owner ------------------------------------------------------

  Shop shop(String name) {
    UUID tenant = insert("insert into tenant (name) values (:name)", Map.of("name", name));
    Map<String, Object> t = Map.of("t", tenant);
    UUID branch =
        insert("insert into branch (tenant_id, code, name) values (:t, 'CMB01', 'Colombo')", t);
    UUID location =
        insert(
            "insert into stock_location (tenant_id, branch_id, name) values (:t, :b, 'Shop floor')",
            Map.of("t", tenant, "b", branch));
    UUID category = insert("insert into category (tenant_id, name) values (:t, 'Medicine')", t);
    UUID tax =
        insert(
            "insert into tax_rate (tenant_id, name, rate, valid_from)"
                + " values (:t, 'VAT standard', 18, date '2024-01-01')",
            t);
    UUID unit = insert("insert into unit (tenant_id, name, symbol) values (:t, 'Strip', 'str')", t);
    UUID product =
        insert(
            "insert into product (tenant_id, category_id, name, tax_rate_id, batch_tracked)"
                + " values (:t, :c, 'Paracetamol 500mg', :tax, true)",
            Map.of("t", tenant, "c", category, "tax", tax));
    UUID sku =
        insert(
            "insert into sku (tenant_id, product_id, sku_code, base_unit_id)"
                + " values (:t, :p, 'PCM-500', :u)",
            Map.of("t", tenant, "p", product, "u", unit));
    UUID supplier = insert("insert into supplier (tenant_id, name) values (:t, 'Hemas Pharma')", t);
    UUID user =
        insert("insert into app_user (tenant_id, full_name) values (:t, 'Kumari Silva')", t);
    return new Shop(tenant, branch, location, sku, supplier, user);
  }

  UUID insert(String sql, Map<String, Object> params) {
    return jdbc.sql(sql + " returning id").params(params).query(UUID.class).single();
  }

  UUID batch(Shop shop, String batchNo, LocalDate expiry) {
    return jdbc.sql(
            "insert into batch (tenant_id, sku_id, location_id, batch_no, expiry_date, unit_cost)"
                + " values (:t, :sku, :loc, :no, :expiry, 42.5) returning id")
        .param("t", shop.tenant())
        .param("sku", shop.sku())
        .param("loc", shop.location())
        .param("no", batchNo, Types.VARCHAR)
        .param("expiry", expiry, Types.DATE)
        .query(UUID.class)
        .single();
  }

  void move(Shop shop, UUID batch, String type, String qty) {
    moveWith(jdbc, shop, batch, type, qty);
  }

  int moveWith(JdbcClient db, Shop shop, UUID batch, String type, String qty) {
    return db.sql(
            "insert into stock_movement (tenant_id, batch_id, location_id, sku_id, type, qty,"
                + " unit_cost, ref_type, ref_id, occurred_at, created_by)"
                + " values (:t, :b, :loc, :sku, :type, :qty, 42.5, 'TEST', :ref, :at, :by)")
        .param("t", shop.tenant())
        .param("b", batch)
        .param("loc", shop.location())
        .param("sku", shop.sku())
        .param("type", type)
        .param("qty", new BigDecimal(qty))
        .param("ref", UUID.randomUUID())
        .param("at", OffsetDateTime.now(ZoneOffset.UTC))
        .param("by", shop.user())
        .update();
  }

  void receipt(Shop shop, String invoiceNo, String status) {
    jdbc.sql(
            "insert into goods_receipt (tenant_id, supplier_id, branch_id, supplier_invoice_no,"
                + " status, posted_at, posted_by) values (:t, :s, :b, :inv, :status,"
                + " case when :status = 'POSTED' then now() end,"
                + " case when :status = 'POSTED' then :by end)")
        .param("t", shop.tenant())
        .param("s", shop.supplier())
        .param("b", shop.branch())
        .param("inv", invoiceNo, Types.VARCHAR)
        .param("status", status)
        .param("by", shop.user())
        .update();
  }

  /** Runs the work as retailos_app with the tenant set, in a transaction that is rolled back. */
  <T> T asApp(Shop shop, Function<JdbcClient, T> work) {
    return new TransactionTemplate(transactionManager)
        .execute(status -> {
          status.setRollbackOnly();
          jdbc.sql("set local role retailos_app").update();
          jdbc.sql("select set_config('app.tenant_id', :t, true)")
              .param("t", shop.tenant().toString())
              .query(String.class)
              .single();
          return work.apply(jdbc);
        });
  }
}
