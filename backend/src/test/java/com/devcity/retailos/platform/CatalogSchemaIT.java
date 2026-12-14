package com.devcity.retailos.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devcity.retailos.IntegrationTest;
import com.devcity.retailos.testdata.TestProduct;
import com.devcity.retailos.testdata.TestShop;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;

/**
 * DB-05: the catalog tables of V2__catalog.sql. All 11 exist; a barcode finds one SKU in a shop,
 * while two shops may stock the same EAN; nothing points into another shop's catalog; a shop sees
 * only its own products (INV-01); and a price change is a new row, so past prices stay (INV-10).
 *
 * <p>Rows are written as the owner; the visibility check runs as retailos_app with the tenant set,
 * in a transaction that is rolled back.
 */
class CatalogSchemaIT extends IntegrationTest {

  static final List<String> TABLES =
      List.of(
          "brand",
          "category",
          "tax_rate",
          "unit",
          "product",
          "sku",
          "unit_conversion",
          "barcode",
          "price_list",
          "price_list_item",
          "discount_rule");

  TestShop pharmacy;
  TestShop grocer;
  TestProduct paracetamol;
  TestProduct rice;

  @BeforeEach
  void twoShops() {
    pharmacy = aShop("City Pharmacy & Mart");
    grocer = aShop("Hill Grocers", "KDY01");
    paracetamol = pharmacy.product("Paracetamol 500mg").sku("PCM-500").create();
    rice = grocer.product("Samba rice 5kg").create();
  }

  @Test
  void createsTheElevenCatalogTables() {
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
  void aBarcodeFindsOneSkuInAShopWhileShopsMayShareAnEan() {
    String ean = "4791234567890";
    addBarcode(pharmacy, paracetamol, ean);
    addBarcode(grocer, rice, ean);

    assertThatThrownBy(() -> addBarcode(pharmacy, paracetamol, ean))
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("barcode_tenant_id_code_key");
  }

  @Test
  void aProductCannotUseAnotherShopsCategory() {
    assertThatThrownBy(() ->
            jdbc.sql(
                    "insert into product (tenant_id, category_id, name, tax_rate_id)"
                        + " values (:t, :otherShopsCategory, 'Panadol', :tax)")
                .param("t", pharmacy.tenant())
                .param("otherShopsCategory", grocer.category())
                .param("tax", pharmacy.taxRate())
                .update())
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("product_tenant_id_category_id_fkey");
  }

  @Test
  void aShopSeesOnlyItsOwnProducts() {
    List<UUID> products =
        asApp(pharmacy.tenant(), db -> db.sql("select id from product").query(UUID.class).list());

    assertThat(products).containsExactly(paracetamol.id());
  }

  @Test
  void aPriceChangeIsANewRowAndThePastPriceStays() {
    UUID retail = pharmacy.priceList();
    OffsetDateTime first = OffsetDateTime.of(2026, 12, 1, 0, 0, 0, 0, ZoneOffset.UTC);
    addPrice(retail, "120.0000", first);
    addPrice(retail, "135.0000", first.plusDays(14));

    assertThat(
            jdbc.sql("select count(*) from price_list_item where price_list_id = :list")
                .param("list", retail)
                .query(Integer.class)
                .single())
        .isEqualTo(2);
    assertThatThrownBy(() -> addPrice(retail, "99.0000", first))
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("duplicate key");
  }

  // ---- Helpers: what each test is about, written as the owner ----------------------------------

  void addBarcode(TestShop shop, TestProduct product, String code) {
    jdbc.sql(
            "insert into barcode (tenant_id, sku_id, code, type) values (:t, :sku, :code, 'EAN13')")
        .param("t", shop.tenant())
        .param("sku", product.sku())
        .param("code", code)
        .update();
  }

  /** A price for paracetamol on one of the pharmacy's lists. */
  void addPrice(UUID list, String price, OffsetDateTime from) {
    jdbc.sql(
            "insert into price_list_item (tenant_id, price_list_id, sku_id, unit_id, price,"
                + " valid_from) values (:t, :list, :sku, :unit, :price, :from)")
        .param("t", pharmacy.tenant())
        .param("list", list)
        .param("sku", paracetamol.sku())
        .param("unit", paracetamol.unit())
        .param("price", new BigDecimal(price))
        .param("from", from)
        .update();
  }
}
