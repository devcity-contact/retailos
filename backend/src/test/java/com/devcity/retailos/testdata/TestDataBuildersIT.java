package com.devcity.retailos.testdata;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.IntegrationTest;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * TEST-02: the builders make what they say. A shop has its branch, register and location; defaults
 * are made once and reused; a product, a batch and a sale are written with the values asked for.
 */
class TestDataBuildersIT extends IntegrationTest {

  @Test
  void aShopHasABranchARegisterAndALocation() {
    TestShop pharmacy = aShop("City Pharmacy & Mart", "GAL01");

    Map<String, Object> shop =
        jdbc.sql(
                "select b.code as branch, r.code as register, l.name as location"
                    + " from branch b join register r on r.branch_id = b.id"
                    + " join stock_location l on l.branch_id = b.id where b.id = :b")
            .param("b", pharmacy.branch())
            .query()
            .singleRow();

    assertThat(shop)
        .containsEntry("branch", "GAL01")
        .containsEntry("register", "R01")
        .containsEntry("location", "Shop floor");
  }

  @Test
  void defaultsAreMadeOnceAndReused() {
    TestShop pharmacy = aShop("City Pharmacy & Mart");

    TestProduct first = pharmacy.product("Paracetamol 500mg").create();
    TestProduct second = pharmacy.product("Amoxicillin 250mg").create();

    assertThat(second.unit()).isEqualTo(first.unit());
    assertThat(second.taxRate()).isEqualTo(first.taxRate());
    assertThat(second.sku()).isNotEqualTo(first.sku());
    assertThat(pharmacy.shift()).isEqualTo(pharmacy.shift());
  }

  @Test
  void aBatchHasTheLotExpiryAndCostAskedFor() {
    TestShop pharmacy = aShop("City Pharmacy & Mart");
    TestProduct panadol = pharmacy.product("Panadol 500mg").batchTracked().create();

    UUID batch =
        pharmacy
            .batch(panadol)
            .lot("B-1001")
            .expires(LocalDate.of(2027, 6, 30))
            .cost("55.25")
            .create();

    assertThat(
            jdbc.sql("select batch_no, expiry_date, unit_cost from batch where id = :id")
                .param("id", batch)
                .query()
                .singleRow())
        .containsEntry("batch_no", "B-1001")
        .containsEntry("expiry_date", java.sql.Date.valueOf("2027-06-30"))
        .hasEntrySatisfying(
            "unit_cost",
            cost -> assertThat((java.math.BigDecimal) cost).isEqualByComparingTo("55.25"));
  }

  @Test
  void aSaleHasItsReceiptNumberAndDay() {
    TestShop grocer = aShop("Hill Grocers", "KDY01");

    UUID sale = grocer.sale().receipt(31).on(LocalDate.of(2026, 12, 1)).create();

    assertThat(
            jdbc.sql("select receipt_no, business_date from sale where id = :id")
                .param("id", sale)
                .query()
                .singleRow())
        .containsEntry("receipt_no", "KDY01-R01-000031")
        .containsEntry("business_date", java.sql.Date.valueOf("2026-12-01"));
  }
}
