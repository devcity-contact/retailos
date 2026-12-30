package com.devcity.retailos.catalog.internal.model;

import com.devcity.retailos.platform.persistence.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.util.Objects;
import java.util.UUID;

/**
 * A code that finds an SKU when it is scanned (dd:barcode, CATL-05): an EAN-13, the GTIN of a GS1
 * 2D code, a scale PLU or the shop's own code. An SKU may have several; one code finds one SKU in a
 * shop. Set on a pack, such as a box of 10 strips, it finds that pack. Never changed: removed and
 * added again.
 */
@Entity
@Table(name = "barcode")
public class Barcode extends TenantEntity {

  /** The kinds of code, as {@link BarcodeFormat} checks them. */
  public enum Type {
    /** A retail barcode: 13 digits, or a 12-digit UPC-A stored with a leading 0. */
    EAN13,
    /** The GTIN in a GS1 2D code (DataMatrix), stored as 14 digits. */
    GS1_DM,
    /** A scale's product number, 1 to 6 digits, found in weight barcodes (CATL-06). */
    PLU,
    /** The shop's own code: letters, digits, dot, dash and underscore. */
    INTERNAL
  }

  @Column(name = "sku_id", nullable = false, updatable = false)
  private UUID skuId;

  @Column(name = "code", nullable = false, updatable = false)
  private String code;

  @Enumerated(EnumType.STRING)
  @Column(name = "type", nullable = false, updatable = false)
  private Type type;

  @Column(name = "unit_id", updatable = false)
  private UUID unitId;

  /** For Hibernate. */
  protected Barcode() {}

  /**
   * @param code already checked and written as {@link BarcodeFormat#check} gives it back
   * @param unitId the pack it is on; empty for the SKU's base unit
   */
  public Barcode(UUID skuId, String code, Type type, UUID unitId) {
    this.skuId = Objects.requireNonNull(skuId, "skuId");
    this.code = Objects.requireNonNull(code, "code");
    this.type = Objects.requireNonNull(type, "type");
    this.unitId = unitId;
  }

  public UUID getSkuId() {
    return skuId;
  }

  public String getCode() {
    return code;
  }

  public Type getType() {
    return type;
  }

  public UUID getUnitId() {
    return unitId;
  }
}
