package com.devcity.retailos.platform;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.IntegrationTest;
import com.devcity.retailos.platform.web.RequestContext;
import com.devcity.retailos.testdata.TestProduct;
import com.devcity.retailos.testdata.TestShop;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * TEST-04 (../Doc/security.html#tenant-isolation): across every shop table, as the application, a
 * shop's rows are invisible to another shop, and with no shop set nothing is visible (INV-01).
 *
 * <p>The tables come from the database, not a list: every table with a {@code tenant_id}, and
 * {@code tenant} itself, so a table added later is covered without touching this test. The pharmacy
 * is given rows in most of them first, so the sweep has something to hide; whatever other tests
 * left in the shared database must stay hidden too.
 */
class RowLevelSecuritySmokeIT extends IntegrationTest {

  TestShop pharmacy;

  @BeforeEach
  void aPharmacyWithData() {
    pharmacy = aShop("City Pharmacy & Mart");
    TestProduct panadol = pharmacy.product("Panadol 500mg").batchTracked().create();
    pharmacy.batch(panadol).lot("B-1001").create();
    pharmacy.supplier("Hemas Pharma");
    pharmacy.sale().create();
    // Roles, permissions, payment types, units and VAT, as at sign-up (DB-11).
    RequestContext.forBackgroundWork(pharmacy.tenant())
        .run(() ->
            new TransactionTemplate(transactionManager)
                .executeWithoutResult(status ->
                    jdbc.sql("select seed_tenant_reference_data(:t)")
                        .param("t", pharmacy.tenant())
                        .query()
                        .listOfRows()));
  }

  @Test
  void thePharmacysRowsAreThereToHide() {
    Map<String, Integer> rows = new LinkedHashMap<>();
    for (String table :
        List.of(
            "branch",
            "register",
            "stock_location",
            "app_user",
            "role",
            "role_permission",
            "tender_type",
            "unit",
            "tax_rate",
            "category",
            "product",
            "sku",
            "batch",
            "supplier",
            "price_list",
            "cash_session",
            "sale")) {
      rows.put(
          table,
          jdbc.sql("select count(*) from " + table + " where tenant_id = :t")
              .param("t", pharmacy.tenant())
              .query(Integer.class)
              .single());
    }

    assertThat(rows).allSatisfy((table, count) -> assertThat(count).as(table).isPositive());
  }

  @Test
  void anotherShopSeesNoneOfThePharmacysRowsInAnyTable() {
    UUID grocer = newShop("Hill Grocers");

    Map<String, Integer> foreignRows =
        asApp(
            grocer,
            db -> {
              Map<String, Integer> counts = new LinkedHashMap<>();
              for (String table : shopTables()) {
                String column = table.equals("tenant") ? "id" : "tenant_id";
                counts.put(
                    table,
                    db.sql("select count(*) from " + table + " where " + column + " <> :me")
                        .param("me", grocer)
                        .query(Integer.class)
                        .single());
              }
              return counts;
            });

    assertThat(foreignRows).hasSizeGreaterThanOrEqualTo(56);
    assertThat(foreignRows).allSatisfy((table, count) -> assertThat(count).as(table).isZero());
  }

  @Test
  void withNoShopSetEveryTableLooksEmpty() {
    Map<String, Integer> visible =
        asApp(
            null,
            db -> {
              Map<String, Integer> counts = new LinkedHashMap<>();
              for (String table : shopTables()) {
                counts.put(
                    table, db.sql("select count(*) from " + table).query(Integer.class).single());
              }
              return counts;
            });

    assertThat(visible).hasSizeGreaterThanOrEqualTo(56);
    assertThat(visible).allSatisfy((table, count) -> assertThat(count).as(table).isZero());
  }

  /** Every table that belongs to a shop: tenant, and those with a tenant_id; not partitions. */
  List<String> shopTables() {
    return jdbc.sql(
            """
            select c.relname from pg_class c join pg_namespace n on n.oid = c.relnamespace
             where n.nspname = 'public' and c.relkind in ('r', 'p') and not c.relispartition
               and (c.relname = 'tenant' or exists (
                    select from pg_attribute a where a.attrelid = c.oid
                       and a.attname = 'tenant_id' and not a.attisdropped))
             order by c.relname
            """)
        .query(String.class)
        .list();
  }
}
