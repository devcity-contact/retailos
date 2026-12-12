package com.devcity.retailos.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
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
 * DB-05: the catalog tables of V2__catalog.sql. All 11 exist; a barcode finds one SKU in a shop,
 * while two shops may stock the same EAN; nothing points into another shop's catalog; a shop sees
 * only its own products (INV-01); and a price change is a new row, so past prices stay (INV-10).
 *
 * <p>Rows are written as the owner; the visibility check runs as retailos_app with the tenant set,
 * in a transaction that is rolled back.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Testcontainers
class CatalogSchemaIT {

  @Container @ServiceConnection
  static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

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

  @Autowired JdbcClient jdbc;

  @Autowired PlatformTransactionManager transactionManager;

  /** One shop's starting catalog: a category, a tax rate, a unit, a product and its SKU. */
  record Shop(UUID tenant, UUID category, UUID taxRate, UUID unit, UUID product, UUID sku) {}

  Shop shopA;
  Shop shopB;

  @BeforeEach
  void twoShops() {
    shopA = shop("City Pharmacy & Mart");
    shopB = shop("Hill Grocers");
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
    addBarcode(shopA, ean);
    addBarcode(shopB, ean);

    assertThatThrownBy(() -> addBarcode(shopA, ean))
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
                .param("t", shopA.tenant())
                .param("otherShopsCategory", shopB.category())
                .param("tax", shopA.taxRate())
                .update())
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("product_tenant_id_category_id_fkey");
  }

  @Test
  void aShopSeesOnlyItsOwnProducts() {
    List<UUID> products =
        new TransactionTemplate(transactionManager)
            .execute(status -> {
              status.setRollbackOnly();
              jdbc.sql("set local role retailos_app").update();
              jdbc.sql("select set_config('app.tenant_id', :t, true)")
                  .param("t", shopA.tenant().toString())
                  .query(String.class)
                  .single();
              return jdbc.sql("select id from product").query(UUID.class).list();
            });

    assertThat(products).containsExactly(shopA.product());
  }

  @Test
  void aPriceChangeIsANewRowAndThePastPriceStays() {
    UUID retail =
        jdbc.sql("insert into price_list (tenant_id, name) values (:t, 'RETAIL') returning id")
            .param("t", shopA.tenant())
            .query(UUID.class)
            .single();
    OffsetDateTime first = OffsetDateTime.of(2026, 12, 1, 0, 0, 0, 0, ZoneOffset.UTC);
    addPrice(shopA, retail, "120.0000", first);
    addPrice(shopA, retail, "135.0000", first.plusDays(14));

    assertThat(
            jdbc.sql("select count(*) from price_list_item where price_list_id = :list")
                .param("list", retail)
                .query(Integer.class)
                .single())
        .isEqualTo(2);
    assertThatThrownBy(() -> addPrice(shopA, retail, "99.0000", first))
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("duplicate key");
  }

  // ---- Helpers: rows written as the owner ------------------------------------------------------

  Shop shop(String name) {
    UUID tenant = insert("insert into tenant (name) values ('" + name.replace("'", "''") + "')");
    UUID category =
        insert("insert into category (tenant_id, name) values ('" + tenant + "', 'Medicine')");
    UUID taxRate =
        insert(
            "insert into tax_rate (tenant_id, name, rate, valid_from) values ('"
                + tenant
                + "', 'VAT standard', 18, '"
                + LocalDate.of(2024, 1, 1)
                + "')");
    UUID unit =
        insert(
            "insert into unit (tenant_id, name, symbol) values ('" + tenant + "', 'Strip', 'str')");
    UUID product =
        insert(
            "insert into product (tenant_id, category_id, name, tax_rate_id) values ('"
                + tenant
                + "', '"
                + category
                + "', 'Paracetamol 500mg', '"
                + taxRate
                + "')");
    UUID sku =
        insert(
            "insert into sku (tenant_id, product_id, sku_code, base_unit_id) values ('"
                + tenant
                + "', '"
                + product
                + "', 'PCM-500', '"
                + unit
                + "')");
    return new Shop(tenant, category, taxRate, unit, product, sku);
  }

  UUID insert(String sql) {
    return jdbc.sql(sql + " returning id").query(UUID.class).single();
  }

  void addBarcode(Shop shop, String code) {
    jdbc.sql(
            "insert into barcode (tenant_id, sku_id, code, type) values (:t, :sku, :code, 'EAN13')")
        .param("t", shop.tenant())
        .param("sku", shop.sku())
        .param("code", code)
        .update();
  }

  void addPrice(Shop shop, UUID list, String price, OffsetDateTime from) {
    jdbc.sql(
            "insert into price_list_item (tenant_id, price_list_id, sku_id, unit_id, price,"
                + " valid_from) values (:t, :list, :sku, :unit, :price, :from)")
        .param("t", shop.tenant())
        .param("list", list)
        .param("sku", shop.sku())
        .param("unit", shop.unit())
        .param("price", new BigDecimal(price))
        .param("from", from)
        .update();
  }
}
