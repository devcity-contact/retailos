package com.devcity.retailos.testdata;

import java.math.BigDecimal;
import java.sql.Types;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A batch of a product at the shop's location (TEST-02): no lot number or expiry and a cost of Rs
 * 42.50 unless told otherwise. Made with {@link TestShop#batch(TestProduct)}.
 */
public final class BatchBuilder {

  private final TestShop shop;
  private final TestProduct product;
  private String lot;
  private LocalDate expiry;
  private BigDecimal unitCost = new BigDecimal("42.5");

  BatchBuilder(TestShop shop, TestProduct product) {
    this.shop = shop;
    this.product = product;
  }

  public BatchBuilder lot(String lotNumber) {
    this.lot = lotNumber;
    return this;
  }

  public BatchBuilder expires(LocalDate day) {
    this.expiry = day;
    return this;
  }

  /** Cost per base unit, e.g. {@code "42.50"}. */
  public BatchBuilder cost(String amount) {
    this.unitCost = new BigDecimal(amount);
    return this;
  }

  public UUID create() {
    return shop.jdbc()
        .sql(
            "insert into batch (tenant_id, sku_id, location_id, batch_no, expiry_date, unit_cost)"
                + " values (:t, :sku, :loc, :lot, :expiry, :cost) returning id")
        .param("t", shop.tenant())
        .param("sku", product.sku())
        .param("loc", shop.location())
        .param("lot", lot, Types.VARCHAR)
        .param("expiry", expiry, Types.DATE)
        .param("cost", unitCost)
        .query(UUID.class)
        .single();
  }
}
