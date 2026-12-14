package com.devcity.retailos.platform;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.IntegrationTest;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * TEST-06: the demo data in ../infra/seed loads on the migrated database, as {@code pnpm seed}
 * loads it locally: two shops with staff, products, stock and sales, consistent end to end; loading
 * again changes nothing; the reset removes the demo shops and nothing else; and, as the Try it step
 * T2-03 asks, with one demo shop set the application sees none of the other's rows (INV-01).
 *
 * <p>The scripts run through a plain {@link JdbcTemplate}: {@code JdbcClient} would read the JSON's
 * colons as named parameters.
 */
class DemoDataIT extends IntegrationTest {

  static final UUID LANKA_RETAIL = UUID.fromString("0190f0de-0000-7000-8000-000000000001");
  static final UUID CITY_PHARMACY = UUID.fromString("0190f0de-0000-7000-8000-000000000002");
  static final Path SEED = Path.of("..", "infra", "seed");

  @Autowired JdbcTemplate plainJdbc;

  @BeforeEach
  void loadTheDemoData() throws IOException {
    run("demo.sql");
  }

  @Test
  void twoShopsWithStaffProductsStockAndTwoWeeksOfSales() {
    for (UUID shop : List.of(LANKA_RETAIL, CITY_PHARMACY)) {
      Map<String, Integer> rows = new LinkedHashMap<>();
      for (String table :
          List.of(
              "branch",
              "register",
              "app_user",
              "user_role",
              "role",
              "product",
              "sku",
              "barcode",
              "batch",
              "stock_movement",
              "stock_balance",
              "goods_receipt",
              "customer",
              "cash_session",
              "sale",
              "sale_line",
              "payment",
              "receipt_registry")) {
        rows.put(table, count("select count(*) from " + table + " where tenant_id = ?", shop));
      }
      assertThat(rows).allSatisfy((table, count) -> assertThat(count).as(table).isPositive());
      assertThat(count("select count(distinct business_date) from sale where tenant_id = ?", shop))
          .as("days with sales")
          .isEqualTo(14);
    }
    assertThat(
            count(
                "select count(*) from tenant_module where tenant_id = ? and enabled",
                CITY_PHARMACY))
        .as("the pharmacy module")
        .isEqualTo(1);
  }

  @Test
  void loadingAgainChangesNothing() throws IOException {
    int sales = count("select count(*) from sale where tenant_id = ?", LANKA_RETAIL);

    run("demo.sql");

    assertThat(count("select count(*) from sale where tenant_id = ?", LANKA_RETAIL))
        .isEqualTo(sales);
  }

  @Test
  void everySaleAddsUpAndIsPaidAndNumbered() {
    for (UUID shop : List.of(LANKA_RETAIL, CITY_PHARMACY)) {
      assertThat(
              count(
                  "select count(*) from sale s where s.tenant_id = ? and (s.subtotal <> (select"
                      + " coalesce(sum(l.line_total), 0) from sale_line l where l.sale_id = s.id"
                      + " and l.business_date = s.business_date) or not exists (select from"
                      + " payment p where p.sale_id = s.id and p.business_date = s.business_date)"
                      + " or not exists (select from receipt_registry r where r.sale_id = s.id))",
                  shop))
          .as("sales whose lines, payment or receipt number don't match")
          .isZero();
    }
  }

  @Test
  void balancesEqualTheLedgerAndNothingExpiredOrBlockedWasSold() {
    for (UUID shop : List.of(LANKA_RETAIL, CITY_PHARMACY)) {
      assertThat(
              count(
                  "select count(*) from stock_balance b where b.tenant_id = ? and b.on_hand <>"
                      + " (select coalesce(sum(m.qty), 0) from stock_movement m"
                      + " where m.batch_id = b.batch_id)",
                  shop))
          .as("balances that differ from the ledger")
          .isZero();
      assertThat(
              count(
                  "select count(*) from sale_line_allocation a join batch b on b.id = a.batch_id"
                      + " where a.tenant_id = ? and (b.status <> 'OPEN'"
                      + " or b.expiry_date <= a.business_date)",
                  shop))
          .as("lines that took stock from an expired or blocked batch (INV-14)")
          .isZero();
    }
    assertThat(
            count(
                "select count(*) from batch where tenant_id = ? and (status = 'BLOCKED'"
                    + " or expiry_date < current_date)",
                CITY_PHARMACY))
        .as("the pharmacy's expired and recalled batches, for the expiry board")
        .isEqualTo(2);
  }

  @Test
  void withOneDemoShopSetTheOthersRowsAreInvisible() {
    // Try it T2-03: connect as the application's role, set one shop, see none of the other's rows.
    Map<String, Integer> foreign =
        asApp(
            LANKA_RETAIL,
            db -> {
              Map<String, Integer> counts = new LinkedHashMap<>();
              for (String table :
                  List.of(
                      "app_user", "product", "batch", "sale", "sale_line", "payment", "customer")) {
                counts.put(
                    table,
                    db.sql("select count(*) from " + table + " where tenant_id = :other")
                        .param("other", CITY_PHARMACY)
                        .query(Integer.class)
                        .single());
              }
              return counts;
            });

    assertThat(foreign).allSatisfy((table, count) -> assertThat(count).as(table).isZero());
  }

  @Test
  void theResetRemovesTheDemoShopsAndNothingElse() throws IOException {
    UUID otherShop = aShop("Hill Grocers", "KDY01").tenant();

    run("reset.sql");

    assertThat(count("select count(*) from tenant where id in (?, ?)", LANKA_RETAIL, CITY_PHARMACY))
        .isZero();
    assertThat(
            count(
                "select count(*) from sale where tenant_id in (?, ?)", LANKA_RETAIL, CITY_PHARMACY))
        .isZero();
    assertThat(count("select count(*) from tenant where id = ?", otherShop)).isEqualTo(1);

    run("demo.sql");
    assertThat(count("select count(*) from tenant where id in (?, ?)", LANKA_RETAIL, CITY_PHARMACY))
        .isEqualTo(2);
  }

  void run(String script) throws IOException {
    plainJdbc.execute(Files.readString(SEED.resolve(script)));
  }

  int count(String sql, Object... args) {
    Integer n = plainJdbc.queryForObject(sql, Integer.class, args);
    return n == null ? 0 : n;
  }
}
