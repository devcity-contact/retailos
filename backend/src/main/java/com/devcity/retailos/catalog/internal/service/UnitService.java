package com.devcity.retailos.catalog.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.catalog.internal.model.PackSize;
import com.devcity.retailos.catalog.internal.model.Unit;
import com.devcity.retailos.catalog.internal.repository.UnitConversionRepository;
import com.devcity.retailos.catalog.internal.repository.UnitConversionRepository.SkuUnit;
import com.devcity.retailos.catalog.internal.repository.UnitRepository;
import com.devcity.retailos.platform.error.CommonError;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.error.InvalidField;
import com.devcity.retailos.platform.error.InvalidRequestException;
import com.devcity.retailos.platform.web.ExpectedVersion;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The shop's units of measure and each SKU's pack units (CATL-02, screen A-24). Stock is always
 * kept in an SKU's base unit; a pack converts to it, e.g. receiving 2 boxes of 10 strips adds 20
 * strips. A unit something is stored in keeps its decimals, and units are archived, never deleted.
 * Every change is audited.
 */
@Service
public class UnitService {

  private final UnitRepository units;
  private final UnitConversionRepository conversions;
  private final BarcodeService barcodes;
  private final AuditApi audit;
  private final Clock clock;

  public UnitService(
      UnitRepository units,
      UnitConversionRepository conversions,
      BarcodeService barcodes,
      AuditApi audit,
      Clock clock) {
    this.units = units;
    this.conversions = conversions;
    this.barcodes = barcodes;
    this.audit = audit;
    this.clock = clock;
  }

  /** A unit, and whether something is stored in it. */
  public record UnitInUse(Unit unit, boolean inUse) {}

  /** An SKU's base unit and its packs, at the SKU's version. */
  public record SkuConversions(UUID skuId, UUID baseUnitId, long version, List<PackSize> packs) {}

  /**
   * The units by name.
   *
   * @param archived whether to include archived ones
   */
  @Transactional(readOnly = true)
  public List<UnitInUse> units(boolean archived) {
    Set<UUID> used = new HashSet<>(units.inUse());
    return units.findAllByOrderByName().stream()
        .filter(u -> archived || !u.isArchived())
        .map(u -> new UnitInUse(u, used.contains(u.getId())))
        .toList();
  }

  /**
   * @throws InvalidRequestException {@code NAME_TAKEN} on {@code name}
   */
  @Transactional
  public UnitInUse add(String name, String symbol, int decimals) {
    checkName(name, null);
    Unit made = save(new Unit(name, symbol, decimals));
    audit.record(AuditEntry.of("unit.created", "unit", made.getId()).after(state(made)));
    return new UnitInUse(made, false);
  }

  /**
   * Renames a unit, changes its decimals while nothing is stored in it, or archives or restores it.
   *
   * @throws DomainException {@code 404 REQ-001}, {@code 412 REQ-006}
   * @throws InvalidRequestException {@code NAME_TAKEN} on {@code name}, {@code UNIT_IN_USE} on
   *     {@code decimals}
   */
  @Transactional
  public UnitInUse change(
      UUID id,
      ExpectedVersion expected,
      String name,
      String symbol,
      int decimals,
      boolean archived) {
    Unit unit = units.findById(id).orElseThrow(() -> new DomainException(CommonError.NOT_FOUND));
    expected.check(unit.getVersion());
    Map<String, Object> before = state(unit);
    boolean inUse = units.inUse().contains(id);
    if (decimals != unit.getDecimals() && inUse) {
      throw new InvalidRequestException("decimals", InvalidField.UNIT_IN_USE);
    }
    checkName(name, id);
    unit.rename(name, symbol);
    unit.countIn(decimals);
    if (archived) {
      unit.archive(clock.instant());
    } else {
      unit.restore();
    }
    Unit changed = save(unit);
    audit.record(AuditEntry.of("unit.changed", "unit", id).before(before).after(state(changed)));
    return new UnitInUse(changed, inUse);
  }

  /**
   * @throws DomainException {@code 404 REQ-001} for an SKU the shop doesn't have
   */
  @Transactional(readOnly = true)
  public SkuConversions conversions(UUID skuId) {
    SkuUnit sku = sku(skuId);
    return new SkuConversions(
        skuId, sku.baseUnitId(), sku.version(), conversions.conversions(skuId));
  }

  /**
   * Replaces an SKU's packs, from the SKU's version read; saving raises it.
   *
   * @throws DomainException {@code 404 REQ-001}, {@code 412 REQ-006}
   * @throws InvalidRequestException {@code INVALID} on {@code packs[i].unitId} (unknown, archived,
   *     the base unit, or twice), {@code TOO_MANY_DECIMALS} on {@code packs[i].factor} (finer than
   *     the base unit is counted), {@code PACK_HAS_BARCODE} on {@code packs} (a pack removed that a
   *     barcode is on, CATL-05)
   */
  @Transactional
  public SkuConversions setConversions(
      UUID skuId, ExpectedVersion expected, List<PackSize> packs, UUID by) {
    SkuUnit sku = sku(skuId);
    expected.check(sku.version());
    Map<UUID, Unit> known = new LinkedHashMap<>();
    units.findAll().forEach(u -> known.put(u.getId(), u));
    List<InvalidField> invalid = new ArrayList<>();
    Set<UUID> seen = new HashSet<>();
    List<PackSize> clean = new ArrayList<>();
    for (int i = 0; i < packs.size(); i++) {
      PackSize pack = packs.get(i);
      Unit unit = known.get(pack.unitId());
      if (unit == null
          || unit.isArchived()
          || pack.unitId().equals(sku.baseUnitId())
          || !seen.add(pack.unitId())) {
        invalid.add(InvalidField.of("packs[" + i + "].unitId", InvalidField.INVALID));
      }
      BigDecimal factor = pack.factor().stripTrailingZeros();
      if (Math.max(factor.scale(), 0) > sku.baseDecimals()) {
        invalid.add(
            InvalidField.of(
                "packs[" + i + "].factor", InvalidField.TOO_MANY_DECIMALS, sku.baseDecimals()));
      }
      clean.add(new PackSize(pack.unitId(), pack.factor()));
    }
    List<PackSize> before = conversions.conversions(skuId);
    for (PackSize pack : before) {
      if (!seen.contains(pack.unitId()) && barcodes.onPack(skuId, pack.unitId())) {
        Unit unit = known.get(pack.unitId());
        invalid.add(
            InvalidField.of(
                "packs", InvalidField.PACK_HAS_BARCODE, unit == null ? "" : unit.getName()));
      }
    }
    if (!invalid.isEmpty()) {
      throw new InvalidRequestException(invalid);
    }
    if (!conversions.touchSku(skuId, expected.version(), by)) {
      throw new DomainException(CommonError.CHANGED);
    }
    conversions.replace(skuId, clean, by);
    SkuConversions after = conversions(skuId);
    audit.record(
        AuditEntry.of("sku.packs_changed", "sku", skuId)
            .before(Map.of("packs", describe(before, known)))
            .after(Map.of("packs", describe(after.packs(), known))));
    return after;
  }

  private SkuUnit sku(UUID skuId) {
    return conversions.sku(skuId).orElseThrow(() -> new DomainException(CommonError.NOT_FOUND));
  }

  private void checkName(String name, UUID self) {
    if (units.existsByNameIgnoreCaseAndIdNot(name.strip(), self == null ? new UUID(0, 0) : self)) {
      throw new InvalidRequestException("name", InvalidField.NAME_TAKEN);
    }
  }

  private Unit save(Unit unit) {
    try {
      return units.saveAndFlush(unit);
    } catch (DataIntegrityViolationException e) {
      throw new InvalidRequestException("name", InvalidField.NAME_TAKEN);
    }
  }

  /** "Box = 10", readable in the audit log. */
  private static List<String> describe(List<PackSize> packs, Map<UUID, Unit> known) {
    return packs.stream()
        .map(p ->
            (known.containsKey(p.unitId()) ? known.get(p.unitId()).getName() : p.unitId())
                + " = "
                + p.factor().stripTrailingZeros().toPlainString())
        .toList();
  }

  private static Map<String, Object> state(Unit unit) {
    return Map.of(
        "name", unit.getName(),
        "symbol", unit.getSymbol(),
        "decimals", unit.getDecimals(),
        "archived", unit.isArchived());
  }
}
