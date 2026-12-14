package com.devcity.retailos.testdata;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** A product and its one SKU (TEST-02). Made with {@link TestShop#product(String)}. */
public final class ProductBuilder {

  private final TestShop shop;
  private final String name;
  private final UUID category;
  private final UUID taxRate;
  private final UUID unit;
  private String skuCode;
  private boolean batchTracked;

  ProductBuilder(TestShop shop, String name) {
    this.shop = shop;
    this.name = name;
    // Made now, so create() writes only the product and SKU (see TestShop).
    this.category = shop.category();
    this.taxRate = shop.taxRate();
    this.unit = shop.unit();
    this.skuCode = "SKU-" + shop.next();
  }

  /** The shop's own code for the SKU; a new one by default. */
  public ProductBuilder sku(String code) {
    this.skuCode = code;
    return this;
  }

  /** Stock is kept per batch with an expiry date. */
  public ProductBuilder batchTracked() {
    this.batchTracked = true;
    return this;
  }

  public TestProduct create() {
    Map<String, Object> product = new HashMap<>(shop.shop());
    product.put("c", category);
    product.put("tax", taxRate);
    product.put("name", name);
    product.put("tracked", batchTracked);
    UUID id =
        shop.insert(
            "insert into product (tenant_id, category_id, name, tax_rate_id, batch_tracked)"
                + " values (:t, :c, :name, :tax, :tracked)",
            product);
    UUID sku =
        shop.insert(
            "insert into sku (tenant_id, product_id, sku_code, base_unit_id)"
                + " values (:t, :p, :code, :u)",
            Map.of("t", shop.tenant(), "p", id, "code", skuCode, "u", unit));
    return new TestProduct(id, sku, unit, taxRate);
  }
}
