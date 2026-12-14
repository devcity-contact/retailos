package com.devcity.retailos.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devcity.retailos.IntegrationTest;
import com.devcity.retailos.testdata.SaleBuilder;
import com.devcity.retailos.testdata.TestProduct;
import com.devcity.retailos.testdata.TestShop;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;

/**
 * DB-07: the sales tables of V4__sales.sql. All 15 exist; a sale lands in its month's partition,
 * and one with an unexpected business date in the default partition rather than failing (INV-02);
 * the application adds sales but never changes them, and can't reach a partition directly, where
 * row-level security wouldn't apply (INV-01); a receipt number is used once per register (INV-06);
 * a line belongs to its sale's day; a payment never holds a card number (INV-11); and a shop sees
 * only its own sales.
 *
 * <p>Rows are written as the owner; the application's view runs as retailos_app with the shop set,
 * in a transaction that is rolled back.
 */
class SalesSchemaIT extends IntegrationTest {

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

  TestShop pharmacy;
  TestShop grocer;
  LocalDate today;

  @BeforeEach
  void twoShops() {
    today = jdbc.sql("select current_date").query(LocalDate.class).single();
    pharmacy = aShop("City Pharmacy & Mart");
    grocer = aShop("Hill Grocers", "KDY01");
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
    UUID thisMonth = pharmacy.sale().on(today).create();
    UUID longAgo = pharmacy.sale().on(LocalDate.of(2001, 1, 15)).create();

    assertThat(partitionOf(thisMonth))
        .isEqualTo("sale_y%sm%02d".formatted(today.getYear(), today.getMonthValue()));
    assertThat(partitionOf(longAgo)).isEqualTo("sale_default");
  }

  @Test
  void theApplicationAddsSalesButNeverChangesThem() {
    SaleBuilder sale = pharmacy.sale().on(today);

    UUID added = asApp(pharmacy.tenant(), db -> sale.create());

    assertThat(added).isNotNull();
    assertThatThrownBy(
            () -> asApp(pharmacy.tenant(), db -> db.sql("update sale set rounding = 1").update()))
        .rootCause()
        .hasMessageContaining("permission denied for table sale");
    assertThatThrownBy(() -> asApp(pharmacy.tenant(), db -> db.sql("delete from sale").update()))
        .rootCause()
        .hasMessageContaining("permission denied for table sale");
  }

  @Test
  void theApplicationCannotReachAPartitionDirectly() {
    String partition = "sale_y%sm%02d".formatted(today.getYear(), today.getMonthValue());

    assertThatThrownBy(() ->
            asApp(
                pharmacy.tenant(),
                db -> db.sql("select count(*) from " + partition).query().singleValue()))
        .rootCause()
        .hasMessageContaining("permission denied for table " + partition);
  }

  @Test
  void aShopSeesOnlyItsOwnSales() {
    UUID mine = pharmacy.sale().create();
    grocer.sale().create();

    List<UUID> visible =
        asApp(pharmacy.tenant(), db -> db.sql("select id from sale").query(UUID.class).list());

    assertThat(visible).containsExactly(mine);
  }

  @Test
  void aReceiptNumberIsUsedOncePerRegister() {
    UUID first = pharmacy.sale().receipt(7).create();
    UUID second = pharmacy.sale().receipt(7).create();
    registerReceipt(pharmacy, 7, first);

    assertThatThrownBy(() -> registerReceipt(pharmacy, 7, second))
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("receipt_registry_pkey");
  }

  @Test
  void aLineBelongsToItsSalesDay() {
    TestProduct panadol = pharmacy.product("Panadol 500mg").create();
    UUID sale = pharmacy.sale().on(today).create();

    line(sale, panadol, today);
    assertThatThrownBy(() -> line(sale, panadol, today.minusDays(1)))
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("violates foreign key constraint");
  }

  @Test
  void aPaymentNeverHoldsACardNumber() {
    UUID sale = pharmacy.sale().on(today).create();

    pay(sale, "4421");
    assertThatThrownBy(() -> pay(sale, "4111111111111111"))
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("payment_reference_check");
  }

  @Test
  void aCreditEntryForASaleNamesItsDay() {
    UUID customer =
        jdbc.sql("insert into customer (tenant_id, name) values (:t, 'Nimal Perera') returning id")
            .param("t", pharmacy.tenant())
            .query(UUID.class)
            .single();
    UUID account =
        jdbc.sql(
                "insert into credit_account (tenant_id, customer_id, credit_limit)"
                    + " values (:t, :c, 25000) returning id")
            .param("t", pharmacy.tenant())
            .param("c", customer)
            .query(UUID.class)
            .single();
    UUID sale = pharmacy.sale().create();

    assertThatThrownBy(() ->
            jdbc.sql(
                    "insert into credit_ledger (tenant_id, account_id, sale_id, ref, amount,"
                        + " occurred_at) values (:t, :a, :s, 'CMB01-R01-000001', 500, now())")
                .param("t", pharmacy.tenant())
                .param("a", account)
                .param("s", sale)
                .update())
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("credit_ledger_check");
  }

  // ---- Helpers: what each test is about, written as the owner ----------------------------------

  void registerReceipt(TestShop shop, int seq, UUID sale) {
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

  void line(UUID sale, TestProduct product, LocalDate day) {
    jdbc.sql(
            "insert into sale_line (tenant_id, sale_id, line_no, sku_id, qty, unit_id, base_qty,"
                + " unit_price, tax_rate_id, tax_rate, tax_amount, line_total, business_date)"
                + " values (:t, :sale, 1, :sku, 1, :u, 1, 118, :tax, 18, 18, 118, :day)")
        .param("t", pharmacy.tenant())
        .param("sale", sale)
        .param("sku", product.sku())
        .param("u", product.unit())
        .param("tax", product.taxRate())
        .param("day", day)
        .update();
  }

  void pay(UUID sale, String reference) {
    jdbc.sql(
            "insert into payment (tenant_id, sale_id, business_date, tender_id, amount, reference)"
                + " values (:t, :sale, :day, :cash, 118, :ref)")
        .param("t", pharmacy.tenant())
        .param("sale", sale)
        .param("day", today)
        .param("cash", pharmacy.cash())
        .param("ref", reference)
        .update();
  }

  String partitionOf(UUID sale) {
    return jdbc.sql("select tableoid::regclass::text from sale where id = :id")
        .param("id", sale)
        .query(String.class)
        .single();
  }
}
