package com.devcity.retailos.catalog.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.catalog.internal.model.Barcode;
import com.devcity.retailos.catalog.internal.model.BarcodeFormat;
import com.devcity.retailos.catalog.internal.model.Gs1;
import com.devcity.retailos.catalog.internal.model.PackSize;
import com.devcity.retailos.catalog.internal.model.Product;
import com.devcity.retailos.catalog.internal.model.ScaleLabel;
import com.devcity.retailos.catalog.internal.model.Sku;
import com.devcity.retailos.catalog.internal.repository.BarcodeRepository;
import com.devcity.retailos.catalog.internal.repository.ProductRepository;
import com.devcity.retailos.catalog.internal.repository.SkuRepository;
import com.devcity.retailos.catalog.internal.repository.UnitConversionRepository;
import com.devcity.retailos.catalog.internal.repository.UnitRepository;
import com.devcity.retailos.platform.error.CommonError;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.error.InvalidField;
import com.devcity.retailos.platform.error.InvalidRequestException;
import com.devcity.retailos.platform.time.BusinessCalendar;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The barcodes that find an SKU when scanned (CATL-05, F-101, screen A-21). An SKU may have
 * several, on its base unit or on one of its packs; each is checked for its type (GS1 numbers by
 * their check digit, {@link BarcodeFormat}) and is unique in the shop, an EAN-13 and the same
 * product's GTIN-14 counting as one. Adding and removing are audited. Registers find codes in their
 * own copy of the catalog, synced from the BarcodeChanged events (CATL-09, PULL tasks); {@link
 * #find} is the admin app's online look-up.
 */
@Service
public class BarcodeService {

  private final BarcodeRepository barcodes;
  private final SkuRepository skus;
  private final ProductRepository products;
  private final UnitRepository units;
  private final UnitConversionRepository conversions;
  private final AuditApi audit;
  private final BusinessCalendar calendar;
  private final CatalogEvents events;

  public BarcodeService(
      BarcodeRepository barcodes,
      SkuRepository skus,
      ProductRepository products,
      UnitRepository units,
      UnitConversionRepository conversions,
      AuditApi audit,
      BusinessCalendar calendar,
      CatalogEvents events) {
    this.barcodes = barcodes;
    this.skus = skus;
    this.products = products;
    this.units = units;
    this.conversions = conversions;
    this.audit = audit;
    this.calendar = calendar;
    this.events = events;
  }

  /**
   * A barcode to add.
   *
   * @param unitId the pack it is on; empty, or the SKU's base unit, for the SKU itself
   */
  public record NewBarcode(String code, Barcode.Type type, UUID unitId) {}

  /** What a scanned code finds: the barcode, its SKU with all its barcodes, and the product. */
  public record Match(Barcode barcode, Sku sku, List<Barcode> skuBarcodes, Product product) {}

  /** How {@link #read} took a scan. */
  public enum ScanKind {
    /** A barcode as it is, which the shop may have. */
    PLAIN,
    /** A GS1 element string: a 2D code's GTIN, batch, expiry, serial. */
    GS1,
    /** A scale label with the weight in it. */
    WEIGHT,
    /** A scale label with the price in it. */
    PRICE
  }

  /**
   * A scan read (CATL-06).
   *
   * @param code what was looked up: the barcode, the GTIN (empty for a GS1 code without one) or the
   *     PLU
   * @param gs1 the fields of a GS1 code; empty otherwise
   * @param label the scale label; empty otherwise
   * @param match what the code finds; empty when the shop has no such code
   */
  public record Scan(
      ScanKind kind, String code, Gs1.Parsed gs1, ScaleLabel.Read label, Match match) {

    /** The weight on a weight label, in the SKU's unit. */
    public BigDecimal quantity() {
      return kind == ScanKind.WEIGHT ? label.value() : null;
    }

    /** The amount on a price label. */
    public BigDecimal price() {
      return kind == ScanKind.PRICE ? label.value() : null;
    }
  }

  /**
   * @throws DomainException {@code 404 REQ-001} for an SKU the shop doesn't have
   * @throws InvalidRequestException see {@link #check}
   */
  @Transactional
  public Barcode add(UUID skuId, NewBarcode request) {
    Sku sku = skus.findById(skuId).orElseThrow(() -> new DomainException(CommonError.NOT_FOUND));
    List<InvalidField> invalid = check("", sku, request);
    if (!invalid.isEmpty()) {
      throw new InvalidRequestException(invalid);
    }
    return create(sku, request, "");
  }

  /**
   * A barcode's rules: it fits its type, it is free in the shop, and its pack is one of the SKU's.
   *
   * @param sku empty for an SKU not made yet, which has no packs
   * @return {@code BARCODE_FORMAT} or {@code CHECK_DIGIT} or {@code BARCODE_TAKEN} on {@code code},
   *     {@code INVALID} on {@code unitId}, each after {@code prefix}
   */
  List<InvalidField> check(String prefix, Sku sku, NewBarcode request) {
    List<InvalidField> invalid = new ArrayList<>();
    BarcodeFormat.Checked checked = BarcodeFormat.check(request.type(), request.code());
    if (!checked.ok()) {
      invalid.add(
          checked.problem() == BarcodeFormat.Problem.CHECK_DIGIT
              ? InvalidField.of(prefix + "code", InvalidField.CHECK_DIGIT)
              : InvalidField.of(
                  prefix + "code", InvalidField.BARCODE_FORMAT, label(request.type())));
    } else {
      barcodes.findByCodeIn(BarcodeFormat.sameCodes(checked.code())).stream()
          .findFirst()
          .ifPresent(taken -> {
            Sku owner = skus.findById(taken.getSkuId()).orElseThrow();
            String product =
                products.findById(owner.getProductId()).map(Product::getName).orElse("");
            invalid.add(
                InvalidField.of(
                    prefix + "code", InvalidField.BARCODE_TAKEN, product, owner.getSkuCode()));
          });
    }
    if (request.unitId() != null && !onSku(sku, request.unitId())) {
      invalid.add(InvalidField.of(prefix + "unitId", InvalidField.INVALID));
    }
    return invalid;
  }

  /**
   * Stores a barcode already checked with {@link #check}; for a new SKU's first one too.
   *
   * @param prefix the field names' prefix, e.g. {@code sku.barcode.}
   */
  Barcode create(Sku sku, NewBarcode request, String prefix) {
    String code = BarcodeFormat.check(request.type(), request.code()).code();
    UUID unitId =
        request.unitId() == null || request.unitId().equals(sku.getBaseUnitId())
            ? null
            : request.unitId();
    Barcode made;
    try {
      made = barcodes.saveAndFlush(new Barcode(sku.getId(), code, request.type(), unitId));
    } catch (DataIntegrityViolationException e) {
      // Someone added the same code a moment ago.
      throw new InvalidRequestException(prefix + "code", InvalidField.CODE_TAKEN);
    }
    events.barcodeAdded(made, sku);
    audit.record(AuditEntry.of("barcode.added", "barcode", made.getId()).after(state(made, sku)));
    return made;
  }

  /**
   * Removes one of an SKU's barcodes, as {@link BarcodeFormat#check} wrote it.
   *
   * @throws DomainException {@code 404 REQ-001} when the SKU has no such barcode
   */
  @Transactional
  public void remove(UUID skuId, String code) {
    Sku sku = skus.findById(skuId).orElseThrow(() -> new DomainException(CommonError.NOT_FOUND));
    Barcode barcode =
        barcodes
            .findBySkuIdAndCode(skuId, code)
            .orElseThrow(() -> new DomainException(CommonError.NOT_FOUND));
    Map<String, Object> before = state(barcode, sku);
    barcodes.delete(barcode);
    barcodes.flush();
    events.barcodeRemoved(barcode, sku);
    audit.record(AuditEntry.of("barcode.removed", "barcode", barcode.getId()).before(before));
  }

  /**
   * Finds what a scanned or typed code is: an EAN-13, a 12-digit UPC-A or a GTIN-14 finds the same
   * product's barcode stored in any of those forms.
   *
   * @throws DomainException {@code 404 REQ-001} for a code the shop doesn't have
   */
  @Transactional(readOnly = true)
  public Match find(String code) {
    return match(barcodes.findByCodeIn(BarcodeFormat.sameCodes(code)))
        .orElseThrow(() -> new DomainException(CommonError.NOT_FOUND));
  }

  /**
   * Reads a whole scan, then finds what it is (CATL-06, F-101, F-204, F-704). A code the shop has
   * wins. Else a GS1 element string finds its (01) GTIN and brings its batch, expiry and serial,
   * and a scale label ({@link ScaleLabel.Layout#DEFAULT}) finds its PLU and brings the weight or
   * price. Anything else is a plain code the shop doesn't have.
   *
   * @param data as the scanner sent it
   * @throws InvalidRequestException {@code BARCODE_FORMAT} or {@code CHECK_DIGIT} on {@code data}
   *     for a GS1 code that isn't one, or a scale label whose last digit is wrong
   */
  @Transactional(readOnly = true)
  public Scan read(String data) {
    String scan = data == null ? "" : data;
    Optional<Match> own = match(barcodes.findByCodeIn(BarcodeFormat.sameCodes(scan)));
    if (own.isPresent()) {
      return new Scan(ScanKind.PLAIN, scan.strip(), null, null, own.get());
    }
    if (Gs1.isElementString(scan)) {
      Gs1.Parsed parsed = Gs1.parse(scan, calendar.today());
      if (!parsed.ok()) {
        throw parsed.problem() == Gs1.Problem.CHECK_DIGIT
            ? new InvalidRequestException("data", InvalidField.CHECK_DIGIT)
            : new InvalidRequestException("data", InvalidField.BARCODE_FORMAT, "GS1");
      }
      Match match =
          parsed.gtin() == null
              ? null
              : match(barcodes.findByCodeIn(BarcodeFormat.sameCodes(parsed.gtin()))).orElse(null);
      return new Scan(ScanKind.GS1, parsed.gtin(), parsed, null, match);
    }
    ScaleLabel.Read label = ScaleLabel.read(scan, ScaleLabel.Layout.DEFAULT);
    if (label != null) {
      if (!label.checkDigitOk()) {
        throw new InvalidRequestException("data", InvalidField.CHECK_DIGIT);
      }
      // A PLU is stored as typed: 01234 or 1234.
      Set<String> plus = Set.of(label.plu(), label.plu().replaceFirst("^0+(?=.)", ""));
      Match match = match(barcodes.findByTypeAndCodeIn(Barcode.Type.PLU, plus)).orElse(null);
      ScanKind kind = label.kind() == ScaleLabel.Kind.WEIGHT ? ScanKind.WEIGHT : ScanKind.PRICE;
      return new Scan(kind, label.plu(), null, label, match);
    }
    return new Scan(ScanKind.PLAIN, scan.strip(), null, null, null);
  }

  private Optional<Match> match(List<Barcode> found) {
    return found.stream()
        .findFirst()
        .map(barcode -> {
          Sku sku = skus.findById(barcode.getSkuId()).orElseThrow();
          Product product = products.findById(sku.getProductId()).orElseThrow();
          return new Match(barcode, sku, forSkus(List.of(sku.getId())).get(sku.getId()), product);
        });
  }

  /** These SKUs' barcodes, by SKU; an SKU without any is given an empty list. */
  @Transactional(readOnly = true)
  public Map<UUID, List<Barcode>> forSkus(Collection<UUID> skuIds) {
    Map<UUID, List<Barcode>> bySku = new LinkedHashMap<>();
    skuIds.forEach(id -> bySku.put(id, new ArrayList<>()));
    if (!skuIds.isEmpty()) {
      barcodes.findBySkuIdInOrderByCode(skuIds).forEach(b -> bySku.get(b.getSkuId()).add(b));
    }
    return bySku;
  }

  /** Whether any of the SKU's barcodes is on this pack, which then can't be removed. */
  boolean onPack(UUID skuId, UUID unitId) {
    return barcodes.existsBySkuIdAndUnitId(skuId, unitId);
  }

  private boolean onSku(Sku sku, UUID unitId) {
    if (sku == null) {
      return false;
    }
    return unitId.equals(sku.getBaseUnitId())
        || conversions.conversions(sku.getId()).stream()
            .map(PackSize::unitId)
            .collect(Collectors.toSet())
            .contains(unitId);
  }

  private static String label(Barcode.Type type) {
    return switch (type) {
      case EAN13 -> "EAN-13";
      case GS1_DM -> "GTIN";
      case PLU -> "PLU";
      case INTERNAL -> "internal";
    };
  }

  private Map<String, Object> state(Barcode barcode, Sku sku) {
    Map<String, Object> state = new LinkedHashMap<>();
    state.put("sku", sku.getSkuCode());
    state.put("code", barcode.getCode());
    state.put("type", barcode.getType().name());
    state.put(
        "pack",
        barcode.getUnitId() == null
            ? ""
            : units.findById(barcode.getUnitId()).map(u -> u.getName()).orElse(""));
    return state;
  }
}
