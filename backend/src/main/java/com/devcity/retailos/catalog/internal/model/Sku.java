package com.devcity.retailos.catalog.internal.model;

import com.devcity.retailos.platform.persistence.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A sellable variant of a product (dd:sku): its own code, such as MP-400, a label such as 400 g,
 * and the base unit its stock is always kept in (INV-04). Prices, barcodes and stock hang off it.
 * CATL-03 makes a product's first SKU; CATL-04 adds and changes variants.
 */
@Entity
@Table(name = "sku")
public class Sku extends TenantEntity {

  @Column(name = "product_id", nullable = false, updatable = false)
  private UUID productId;

  @Column(name = "sku_code", nullable = false)
  private String skuCode;

  @Column(name = "variant_label")
  private String variantLabel;

  @Column(name = "base_unit_id", nullable = false)
  private UUID baseUnitId;

  @Column(name = "archived_at", columnDefinition = "timestamptz")
  private Instant archivedAt;

  /** For Hibernate. */
  protected Sku() {}

  public Sku(UUID productId, String skuCode, String variantLabel, UUID baseUnitId) {
    this.productId = Objects.requireNonNull(productId, "productId");
    String code = Objects.requireNonNull(skuCode, "skuCode").strip();
    if (code.isEmpty()) {
      throw new IllegalArgumentException("An SKU needs a code");
    }
    this.skuCode = code;
    this.variantLabel =
        variantLabel == null || variantLabel.isBlank() ? null : variantLabel.strip();
    this.baseUnitId = Objects.requireNonNull(baseUnitId, "baseUnitId");
  }

  public UUID getProductId() {
    return productId;
  }

  public String getSkuCode() {
    return skuCode;
  }

  public String getVariantLabel() {
    return variantLabel;
  }

  public UUID getBaseUnitId() {
    return baseUnitId;
  }

  public boolean isArchived() {
    return archivedAt != null;
  }
}
