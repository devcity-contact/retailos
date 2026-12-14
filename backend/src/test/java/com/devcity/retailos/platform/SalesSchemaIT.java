package com.devcity.retailos.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
 * DB-07: the sales tables of V4__sales.sql. All 15 exist; a sale lands in its month's partition,
 * and one with an unexpected business date in the default partition rather than failing (INV-02);
 * the application adds sales but never changes them, and can't reach a partition directly, where
 * row-level security wouldn't apply (INV-01); a receipt number is used once per register (INV-06);
 * a line belongs to its sale's day; a payment never holds a card number (INV-11); and a shop sees
 * only its own sales.
 *
 * <p>Rows are written as the owner; the application's view runs as retailos_app with the tenant
 * set, in a transaction that is rolled back.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Testcontainers
class SalesSchemaIT {

  @Container @ServiceConnection
  static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

  static final List<String> TABLES =
      List.of(
          "customer",
          "credit_account",
          "tender_type",
          "sale",
          "receipt_registry",
          "sale_line",
          "sale_line_allocation",
          "payment",
          "sale_return",
          "sale_return_line",
          "refund_payment",
          "held_bill",
          "credit_ledger",
          "tax_document",
          "fiscal_submission");

  @Autowired JdbcClient jdbc;

  @Autowired PlatformTransactionManager transactionManager;

  /** One shop, ready to sell: a register with an open shift, a price list, an SKU and cash. */
  record Shop(
      UUID tenant,
      UUID branch,
      UUID register,
      UUID cashier,
      UUID shift,
      UUID priceList,
      UUID sku,
      UUID unit,
      UUID taxRate,
      UUID cash) {}

  Shop shopA;
  Shop shopB;
  LocalDate today;

  @BeforeEach
  void twoShops() {
    today = jdbc.sql("select current_date").query(LocalDate.class).single();
    shopA = shop("City Pharmacy & Mart");
    shopB = shop("Hill Grocers");
  }

  @Test
  void createsTheFifteenSalesTables() {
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
  void aSaleLandsInItsMonthOrElseTheDefaultPartition() {
    UUID thisMonth = sale(shopA, 1, today);
    UUID longAgo = sale(shopA, 2, LocalDate.of(2001, 1, 15));

    assertThat(partitionOf(thisMonth))
        .isEqualTo("sale_y%sm%02d".formatted(today.getYear(), today.getMonthValue()));
    assertThat(partitionOf(longAgo)).isEqualTo("sale_default");
  }

  @Test
  void theApplicationAddsSalesButNeverChangesThem() {
    Integer added = asApp(shopA, db -> insertSale(db, shopA, 1, today));

    assertThat(added).isEqualTo(1);
    assertThatThrownBy(() -> asApp(shopA, db -> db.sql("update sale set rounding = 1").update()))
        .rootCause()
        .hasMessageContaining("permission denied for table sale");
    assertThatThrownBy(() -> asApp(shopA, db -> db.sql("delete from sale").update()))
        .rootCause()
        .hasMessageContaining("permission denied for table sale");
  }

  @Test
  void theApplicationCannotReachAPartitionDirectly() {
    String partition = "sale_y%sm%02d".formatted(today.getYear(), today.getMonthValue());

    assertThatThrownBy(() ->
            asApp(shopA, db -> db.sql("select count(*) from " + partition).query().singleValue()))
        .rootCause()
        .hasMessageContaining("permission denied for table " + partition);
  }

  @Test
  void aShopSeesOnlyItsOwnSales() {
    UUID mine = sale(shopA, 1, today);
    sale(shopB, 1, today);

    List<UUID> visible = asApp(shopA, db -> db.sql("select id from sale").query(UUID.class).list());

    assertThat(visible).containsExactly(mine);
  }

  @Test
  void aReceiptNumberIsUsedOncePerRegister() {
    UUID first = sale(shopA, 7, today);
    UUID second = sale(shopA, 7, today);
    register(shopA, 7, first);

    assertThatThrownBy(() -> register(shopA, 7, second))
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("receipt_registry_pkey");
  }

  @Test
  void aLineBelongsToItsSalesDay() {
    UUID sale = sale(shopA, 1, today);

    line(sale, today);
    assertThatThrownBy(() -> line(sale, today.minusDays(1)))
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("violates foreign key constraint");
  }

  @Test
  void aPaymentNeverHoldsACardNumber() {
    UUID sale = sale(shopA, 1, today);

    pay(sale, "4421");
    assertThatThrownBy(() -> pay(sale, "4111111111111111"))
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("payment_reference_check");
  }

  @Test
  void aCreditEntryForASaleNamesItsDay() {
    UUID customer =
        insert(
            "insert into customer (tenant_id, name) values (:t, 'Nimal Perera')",
            Map.of("t", shopA.tenant()));
    UUID account =
        insert(
            "insert into credit_account (tenant_id, customer_id, credit_limit) values (:t, :c,"
                + " 25000)",
            Map.of("t", shopA.tenant(), "c", customer));
    UUID sale = sale(shopA, 1, today);

    assertThatThrownBy(() ->
            jdbc.sql(
                    "insert into credit_ledger (tenant_id, account_id, sale_id, ref, amount,"
                        + " occurred_at) values (:t, :a, :s, 'CMB01-R01-000001', 500, now())")
                .param("t", shopA.tenant())
                .param("a", account)
                .param("s", sale)
                .update())
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("credit_ledger_check");
  }

  // ---- Helpers: rows written as the owner ------------------------------------------------------

  Shop shop(String name) {
    UUID tenant = insert("insert into tenant (name) values (:name)", Map.of("name", name));
    Map<String, Object> t = Map.of("t", tenant);
    UUID branch =
        insert("insert into branch (tenant_id, code, name) values (:t, 'CMB01', 'Colombo')", t);
    UUID register =
        insert(
            "insert into register (tenant_id, branch_id, code) values (:t, :b, 'R01')",
            Map.of("t", tenant, "b", branch));
    UUID cashier =
        insert("insert into app_user (tenant_id, full_name) values (:t, 'Kumari Silva')", t);
    UUID shift =
        insert(
            "insert into cash_session (tenant_id, register_id, opened_by, opened_at, business_date,"
                + " opening_float) values (:t, :r, :c, now(), current_date, 5000)",
            Map.of("t", tenant, "r", register, "c", cashier));
    UUID priceList = insert("insert into price_list (tenant_id, name) values (:t, 'RETAIL')", t);
    UUID category = insert("insert into category (tenant_id, name) values (:t, 'Medicine')", t);
    UUID taxRate =
        insert(
            "insert into tax_rate (tenant_id, name, rate, valid_from)"
                + " values (:t, 'VAT standard', 18, date '2024-01-01')",
            t);
    UUID unit = insert("insert into unit (tenant_id, name, symbol) values (:t, 'Strip', 'str')", t);
    UUID product =
        insert(
            "insert into product (tenant_id, category_id, name, tax_rate_id)"
                + " values (:t, :c, 'Paracetamol 500mg', :tax)",
            Map.of("t", tenant, "c", category, "tax", taxRate));
    UUID sku =
        insert(
            "insert into sku (tenant_id, product_id, sku_code, base_unit_id)"
                + " values (:t, :p, 'PCM-500', :u)",
            Map.of("t", tenant, "p", product, "u", unit));
    UUID cash =
        insert("insert into tender_type (tenant_id, code, name) values (:t, 'CASH', 'Cash')", t);
    return new Shop(tenant, branch, register, cashier, shift, priceList, sku, unit, taxRate, cash);
  }

  UUID insert(String sql, Map<String, Object> params) {
    return jdbc.sql(sql + " returning id").params(params).query(UUID.class).single();
  }

  UUID sale(Shop shop, int seq, LocalDate day) {
    UUID id = UUID.randomUUID();
    saleWith(jdbc, shop, id, seq, day);
    return id;
  }

  int insertSale(JdbcClient db, Shop shop, int seq, LocalDate day) {
    return saleWith(db, shop, UUID.randomUUID(), seq, day);
  }

  int saleWith(JdbcClient db, Shop shop, UUID id, int seq, LocalDate day) {
    return db.sql(
            "insert into sale (id, tenant_id, branch_id, register_id, cash_session_id, receipt_no,"
                + " receipt_seq, status, price_list_id, subtotal, tax_total, grand_total,"
                + " completed_at, business_date, cashier_id, register_app_ver)"
                + " values (:id, :t, :b, :r, :s, :no, :seq, 'COMPLETED', :pl, 118, 18, 118,"
                + " :at, :day, :c, '1.0.0')")
        .param("id", id)
        .param("t", shop.tenant())
        .param("b", shop.branch())
        .param("r", shop.register())
        .param("s", shop.shift())
        .param("no", "CMB01-R01-%06d".formatted(seq))
        .param("seq", seq)
        .param("pl", shop.priceList())
        .param("at", OffsetDateTime.now(ZoneOffset.UTC))
        .param("day", day)
        .param("c", shop.cashier())
        .update();
  }

  void register(Shop shop, int seq, UUID sale) {
    jdbc.sql(
            "insert into receipt_registry (tenant_id, register_id, receipt_seq, sale_id,"
                + " business_date) values (:t, :r, :seq, :sale, :day)")
        .param("t", shop.tenant())
        .param("r", shop.register())
        .param("seq", seq)
        .param("sale", sale)
        .param("day", today)
        .update();
  }

  void line(UUID sale, LocalDate day) {
    jdbc.sql(
            "insert into sale_line (tenant_id, sale_id, line_no, sku_id, qty, unit_id, base_qty,"
                + " unit_price, tax_rate_id, tax_rate, tax_amount, line_total, business_date)"
                + " values (:t, :sale, 1, :sku, 1, :u, 1, 118, :tax, 18, 18, 118, :day)")
        .param("t", shopA.tenant())
        .param("sale", sale)
        .param("sku", shopA.sku())
        .param("u", shopA.unit())
        .param("tax", shopA.taxRate())
        .param("day", day)
        .update();
  }

  void pay(UUID sale, String reference) {
    jdbc.sql(
            "insert into payment (tenant_id, sale_id, business_date, tender_id, amount, reference)"
                + " values (:t, :sale, :day, :cash, 118, :ref)")
        .param("t", shopA.tenant())
        .param("sale", sale)
        .param("day", today)
        .param("cash", shopA.cash())
        .param("ref", reference)
        .update();
  }

  String partitionOf(UUID sale) {
    return jdbc.sql("select tableoid::regclass::text from sale where id = :id")
        .param("id", sale)
        .query(String.class)
        .single();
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
