package com.devcity.retailos.inventory.internal.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devcity.retailos.inventory.internal.model.NewStockMovement;
import com.devcity.retailos.platform.money.Money;
import com.devcity.retailos.platform.money.Quantity;
import com.devcity.retailos.platform.web.RequestContext;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * DB-12's JdbcClient example, as the application's database role: movements are appended with the
 * shop taken from the transaction and the batch's location and SKU copied on; the stock on hand is
 * their sum; and a movement for another shop's batch is refused (INV-01, INV-04, TNT-02).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Testcontainers
class StockLedgerRepositoryIT {

  @Container @ServiceConnection
  static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

  @Autowired StockLedgerRepository ledger;

  @Autowired JdbcClient jdbc;

  @Autowired PlatformTransactionManager transactionManager;

  /** A shop with one batch and a person to record movements. */
  record Shop(UUID tenant, UUID batch, UUID user) {}

  Shop shopA;
  Shop shopB;

  @BeforeEach
  void twoShops() {
    shopA = shop("City Pharmacy & Mart");
    shopB = shop("Hill Grocers");
  }

  @Test
  void movementsAddUpToTheStockOnHand() {
    Quantity onHand =
        inShop(
            shopA,
            () -> {
              ledger.append(movement(shopA, "RECEIPT", "100", null));
              ledger.append(movement(shopA, "SALE", "-2.5", null));
              ledger.append(movement(shopA, "ADJUST_OUT", "-1", "DAMAGED"));
              return ledger.onHand(shopA.batch());
            });

    assertThat(onHand).isEqualTo(Quantity.of("96.5"));
  }

  @Test
  void aMovementTakesItsShopFromTheTransactionAndItsPlaceFromTheBatch() {
    List<Map<String, Object>> rows =
        inShop(
            shopA,
            () -> {
              ledger.append(movement(shopA, "RECEIPT", "24", null));
              return jdbc.sql(
                      "select m.tenant_id, m.location_id = b.location_id as same_location,"
                          + " m.sku_id = b.sku_id as same_sku"
                          + " from stock_movement m join batch b on b.id = m.batch_id")
                  .query()
                  .listOfRows();
            });

    assertThat(rows).hasSize(1);
    assertThat(rows.getFirst())
        .containsEntry("tenant_id", shopA.tenant())
        .containsEntry("same_location", true)
        .containsEntry("same_sku", true);
  }

  @Test
  void aMovementForAnotherShopsBatchIsRefused() {
    assertThatThrownBy(() ->
            inShop(
                shopA,
                () -> {
                  ledger.append(movement(shopB, "RECEIPT", "10", null));
                  return null;
                }))
        .isInstanceOf(EmptyResultDataAccessException.class)
        .hasMessageContaining("in this shop");
  }

  // ---- Helpers ---------------------------------------------------------------------------------

  NewStockMovement movement(Shop shop, String type, String qty, String reason) {
    return new NewStockMovement(
        shop.batch(),
        type,
        Quantity.of(qty),
        Money.of("42.5"),
        "TEST",
        UUID.randomUUID(),
        reason,
        Instant.parse("2026-12-14T09:00:00Z"),
        shop.user());
  }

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
            "insert into product (tenant_id, category_id, name, tax_rate_id)"
                + " values (:t, :c, 'Paracetamol 500mg', :tax)",
            Map.of("t", tenant, "c", category, "tax", tax));
    UUID sku =
        insert(
            "insert into sku (tenant_id, product_id, sku_code, base_unit_id)"
                + " values (:t, :p, 'PCM-500', :u)",
            Map.of("t", tenant, "p", product, "u", unit));
    UUID batch =
        insert(
            "insert into batch (tenant_id, sku_id, location_id, batch_no, unit_cost)"
                + " values (:t, :sku, :loc, 'B-1001', 42.5)",
            Map.of("t", tenant, "sku", sku, "loc", location));
    UUID user =
        insert("insert into app_user (tenant_id, full_name) values (:t, 'Kumari Silva')", t);
    return new Shop(tenant, batch, user);
  }

  UUID insert(String sql, Map<String, Object> params) {
    return jdbc.sql(sql + " returning id").params(params).query(UUID.class).single();
  }

  /** Runs the work for the shop, as retailos_app, in a transaction that is rolled back. */
  <T> T inShop(Shop shop, Supplier<T> work) {
    AtomicReference<T> result = new AtomicReference<>();
    RequestContext.forBackgroundWork(shop.tenant())
        .run(() ->
            result.set(
                new TransactionTemplate(transactionManager)
                    .execute(status -> {
                      status.setRollbackOnly();
                      jdbc.sql("set local role retailos_app").update();
                      return work.get();
                    })));
    return result.get();
  }
}
