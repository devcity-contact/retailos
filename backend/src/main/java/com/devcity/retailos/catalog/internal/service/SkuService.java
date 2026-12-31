package com.devcity.retailos.catalog.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.catalog.internal.model.Sku;
import com.devcity.retailos.catalog.internal.model.Unit;
import com.devcity.retailos.catalog.internal.repository.ProductRepository;
import com.devcity.retailos.catalog.internal.repository.SkuRepository;
import com.devcity.retailos.catalog.internal.repository.UnitRepository;
import com.devcity.retailos.catalog.internal.service.BarcodeService.NewBarcode;
import com.devcity.retailos.platform.error.CommonError;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.error.InvalidField;
import com.devcity.retailos.platform.error.InvalidRequestException;
import com.devcity.retailos.platform.web.ExpectedVersion;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A product's SKUs, its sellable variants (CATL-04, screen A-21). An SKU's code is unique in the
 * shop, whatever the case; its base unit, which stock is always kept in (INV-04), is chosen once
 * and never changes; one sold by weight is counted in decimals, such as kilograms; its reorder
 * level is no finer than its unit. A product keeps at least one active SKU. Every change is
 * audited.
 */
@Service
public class SkuService {

  private final SkuRepository skus;
  private final ProductRepository products;
  private final UnitRepository units;
  private final BarcodeService barcodes;
  private final AuditApi audit;
  private final Clock clock;
  private final CatalogEvents events;

  public SkuService(
      SkuRepository skus,
      ProductRepository products,
      UnitRepository units,
      BarcodeService barcodes,
      AuditApi audit,
      Clock clock,
      CatalogEvents events) {
    this.skus = skus;
    this.products = products;
    this.units = units;
    this.barcodes = barcodes;
    this.audit = audit;
    this.clock = clock;
    this.events = events;
  }

  /**
   * Adds a variant to a product, with its first barcode if one is given.
   *
   * @param barcode empty for none
   * @throws DomainException {@code 404 REQ-001} for a product the shop doesn't have
   * @throws InvalidRequestException see {@link #check}, with field names as given, and {@link
   *     BarcodeService#check} under {@code barcode.}
   */
  @Transactional
  public Sku add(UUID productId, UUID baseUnitId, Sku.Details details, NewBarcode barcode) {
    products.findById(productId).orElseThrow(() -> new DomainException(CommonError.NOT_FOUND));
    List<InvalidField> invalid = check("", baseUnitId, details, null, true);
    if (barcode != null) {
      invalid.addAll(barcodes.check("barcode.", null, barcode));
    }
    if (!invalid.isEmpty()) {
      throw new InvalidRequestException(invalid);
    }
    Sku made = create(productId, baseUnitId, details, "");
    if (barcode != null) {
      barcodes.create(made, barcode, "barcode.");
    }
    return made;
  }

  /**
   * Makes an SKU already checked with {@link #check}; for a product's first SKU too.
   *
   * @param prefix the field names' prefix, e.g. {@code sku.} for a product's first SKU
   */
  Sku create(UUID productId, UUID baseUnitId, Sku.Details details, String prefix) {
    Sku made;
    try {
      made = skus.saveAndFlush(new Sku(productId, baseUnitId, details));
    } catch (DataIntegrityViolationException e) {
      throw new InvalidRequestException(prefix + "skuCode", InvalidField.CODE_TAKEN);
    }
    events.skuChanged(made);
    audit.record(AuditEntry.of("sku.created", "sku", made.getId()).after(state(made)));
    return made;
  }

  /**
   * Changes a variant's code, label, weighing, reorder level, or archives or restores it, from the
   * version read. Its base unit never changes.
   *
   * @throws DomainException {@code 404 REQ-001}, {@code 412 REQ-006}
   * @throws InvalidRequestException see {@link #check}; {@code LAST_SKU} on {@code archived}
   */
  @Transactional
  public Sku change(UUID id, ExpectedVersion expected, Sku.Details details, boolean archived) {
    Sku sku = skus.findById(id).orElseThrow(() -> new DomainException(CommonError.NOT_FOUND));
    expected.check(sku.getVersion());
    List<InvalidField> invalid = check("", sku.getBaseUnitId(), details, sku, false);
    if (archived
        && !sku.isArchived()
        && skus.countByProductIdAndArchivedAtIsNull(sku.getProductId()) <= 1) {
      invalid.add(InvalidField.of("archived", InvalidField.LAST_SKU));
    }
    if (!invalid.isEmpty()) {
      throw new InvalidRequestException(invalid);
    }
    Map<String, Object> before = state(sku);
    sku.describe(details);
    if (archived) {
      sku.archive(clock.instant());
    } else {
      sku.restore();
    }
    Sku changed;
    try {
      changed = skus.saveAndFlush(sku);
    } catch (DataIntegrityViolationException e) {
      throw new InvalidRequestException("skuCode", InvalidField.CODE_TAKEN);
    }
    events.skuChanged(changed);
    audit.record(AuditEntry.of("sku.changed", "sku", id).before(before).after(state(changed)));
    return changed;
  }

  /**
   * An SKU's rules: its code free in the shop, its unit the shop's (and active, for a new one),
   * sold by weight only in a unit counted in decimals, and a reorder level no finer than the unit.
   *
   * @return {@code CODE_TAKEN} on {@code skuCode}, {@code INVALID} on {@code baseUnitId}, {@code
   *     WEIGHT_UNIT} on {@code soldByWeight}, {@code TOO_MANY_DECIMALS} on {@code reorderLevel},
   *     each after {@code prefix}
   */
  List<InvalidField> check(
      String prefix, UUID baseUnitId, Sku.Details details, Sku self, boolean newUnit) {
    List<InvalidField> invalid = new ArrayList<>();
    String code = details.skuCode().strip();
    boolean taken =
        self == null
            ? skus.existsBySkuCodeIgnoreCase(code)
            : skus.existsBySkuCodeIgnoreCaseAndIdNot(code, self.getId());
    if (taken) {
      invalid.add(InvalidField.of(prefix + "skuCode", InvalidField.CODE_TAKEN));
    }
    Unit unit = units.findById(baseUnitId).filter(u -> !newUnit || !u.isArchived()).orElse(null);
    if (unit == null) {
      invalid.add(InvalidField.of(prefix + "baseUnitId", InvalidField.INVALID));
      return invalid;
    }
    if (details.soldByWeight() && unit.getDecimals() == 0) {
      invalid.add(InvalidField.of(prefix + "soldByWeight", InvalidField.WEIGHT_UNIT));
    }
    BigDecimal level = details.reorderLevel();
    if (level != null && Math.max(level.stripTrailingZeros().scale(), 0) > unit.getDecimals()) {
      invalid.add(
          InvalidField.of(
              prefix + "reorderLevel", InvalidField.TOO_MANY_DECIMALS, unit.getDecimals()));
    }
    return invalid;
  }

  private static Map<String, Object> state(Sku sku) {
    Sku.Details d = sku.details();
    Map<String, Object> state = new LinkedHashMap<>();
    state.put("skuCode", d.skuCode());
    state.put("variantLabel", d.variantLabel() == null ? "" : d.variantLabel());
    state.put("soldByWeight", d.soldByWeight());
    state.put(
        "reorderLevel",
        d.reorderLevel() == null ? "" : d.reorderLevel().stripTrailingZeros().toPlainString());
    state.put("archived", sku.isArchived());
    return state;
  }
}
