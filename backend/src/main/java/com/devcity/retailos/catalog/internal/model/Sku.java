package com.devcity.retailos.catalog.internal.model;

import com.devcity.retailos.platform.money.Quantity;
import com.devcity.retailos.platform.persistence.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A sellable variant of a product (dd:sku): its own code, such as MP-400, a label such as 400 g,
 * the base unit its stock is always kept in (INV-04), which never changes, whether it is sold by
 * weight, and the stock level that raises a low-stock alert. Prices, barcodes and stock hang off it
 * (CATL-03, CATL-04). Archived, never deleted.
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

  @Column(name = "base_unit_id", nullable = false, updatable = false)
  private UUID baseUnitId;

  @Column(name = "sold_by_weight", nullable = false)
  private boolean soldByWeight;

  @Column(name = "reorder_level", precision = 14, scale = 3)
  private BigDecimal reorderLevel;

  @Column(name = "archived_at", columnDefinition = "timestamptz")
  private Instant archivedAt;

  /** For Hibernate. */
  protected Sku() {}

  public Sku(UUID productId, UUID baseUnitId, Details details) {
    this.productId = Objects.requireNonNull(productId, "productId");
    this.baseUnitId = Objects.requireNonNull(baseUnitId, "baseUnitId");
    set(details);
  }

  /**
   * What a person sets on an SKU, besides its base unit, which never changes.
   *
   * @param reorderLevel in the base unit; empty for none
   */
  public record Details(
      String skuCode, String variantLabel, boolean soldByWeight, BigDecimal reorderLevel) {}

  public void describe(Details details) {
    set(details);
  }

  public Details details() {
    return new Details(skuCode, variantLabel, soldByWeight, reorderLevel);
  }

  private void set(Details details) {
    String code = Objects.requireNonNull(details.skuCode(), "skuCode").strip();
    if (code.isEmpty()) {
      throw new IllegalArgumentException("An SKU needs a code");
    }
    this.skuCode = code;
    this.variantLabel =
        details.variantLabel() == null || details.variantLabel().isBlank()
            ? null
            : details.variantLabel().strip();
    this.soldByWeight = details.soldByWeight();
    // Quantities always have 3 decimal places, as numeric(14,3) gives them back (INV-03).
    this.reorderLevel =
        details.reorderLevel() == null
            ? null
            : details.reorderLevel().setScale(Quantity.SCALE, RoundingMode.UNNECESSARY);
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

  public boolean isSoldByWeight() {
    return soldByWeight;
  }

  public BigDecimal getReorderLevel() {
    return reorderLevel;
  }

  public boolean isArchived() {
    return archivedAt != null;
  }

  /** Hides it from pickers and the register; past sales and stock keep it. */
  public void archive(Instant at) {
    if (archivedAt == null) {
      archivedAt = Objects.requireNonNull(at, "at");
    }
  }

  public void restore() {
    archivedAt = null;
  }
}
