package com.devcity.retailos.catalog.internal.web;

import com.devcity.retailos.catalog.internal.model.Unit;
import com.devcity.retailos.catalog.internal.repository.UnitConversionRepository.Conversion;
import com.devcity.retailos.catalog.internal.service.UnitService;
import com.devcity.retailos.catalog.internal.service.UnitService.SkuConversions;
import com.devcity.retailos.catalog.internal.service.UnitService.UnitInUse;
import com.devcity.retailos.platform.web.ETags;
import com.devcity.retailos.platform.web.ExpectedVersion;
import com.devcity.retailos.platform.web.RequestContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Units of measure, for screen A-24 and the product editor, and an SKU's pack units (CATL-02). Read
 * like the categories ({@link CategoriesController#READ}), plus {@code stock.receive}, since
 * receiving converts packs; changing them needs {@code catalog.edit}.
 */
@RestController
class UnitsController {

  static final String READ =
      CategoriesController.READ + " or hasPermission('any', 'stock.receive')";

  private final UnitService units;

  UnitsController(UnitService units) {
    this.units = units;
  }

  /**
   * @param archived true to include archived units
   */
  @GetMapping(path = "/api/v1/units", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(READ)
  public List<UnitView> listUnits(
      @RequestParam(name = "archived", defaultValue = "false") boolean archived) {
    return units.units(archived).stream().map(UnitView::of).toList();
  }

  @PostMapping(
      path = "/api/v1/units",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(CategoriesController.EDIT)
  @ResponseStatus(HttpStatus.CREATED)
  public ResponseEntity<UnitView> addUnit(@Valid @RequestBody NewUnit request) {
    UnitInUse made = units.add(request.name(), request.symbol(), request.decimals());
    return ResponseEntity.created(URI.create("/api/v1/units/" + made.unit().getId()))
        .eTag(ETags.of(made.unit().getVersion()))
        .body(UnitView.of(made));
  }

  @PutMapping(
      path = "/api/v1/units/{id}",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(CategoriesController.EDIT)
  public ResponseEntity<UnitView> changeUnit(
      @PathVariable UUID id,
      @RequestHeader(HttpHeaders.IF_MATCH) ExpectedVersion expected,
      @Valid @RequestBody UnitChange request) {
    UnitInUse changed =
        units.change(
            id, expected, request.name(), request.symbol(), request.decimals(), request.archived());
    return ETags.ok(UnitView.of(changed), changed.unit().getVersion());
  }

  @GetMapping(
      path = "/api/v1/skus/{id}/unit-conversions",
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(READ)
  public ResponseEntity<ConversionsView> skuConversions(@PathVariable UUID id) {
    SkuConversions found = units.conversions(id);
    return ETags.ok(ConversionsView.of(found), found.version());
  }

  /** The If-Match is the SKU's version: the packs are part of the SKU, and saving raises it. */
  @PutMapping(
      path = "/api/v1/skus/{id}/unit-conversions",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(CategoriesController.EDIT)
  public ResponseEntity<ConversionsView> setSkuConversions(
      @PathVariable UUID id,
      @RequestHeader(HttpHeaders.IF_MATCH) ExpectedVersion expected,
      @Valid @RequestBody ConversionsChange request) {
    SkuConversions saved =
        units.setConversions(
            id,
            expected,
            request.packs().stream().map(p -> new Conversion(p.unitId(), p.factor())).toList(),
            RequestContext.current().map(RequestContext::userId).orElse(null));
    return ETags.ok(ConversionsView.of(saved), saved.version());
  }

  /**
   * A new unit.
   *
   * @param symbol short, for receipts and lists: pcs, kg, box
   * @param decimals how finely it is counted: 0 for whole pieces, up to 3 for kg to the gram
   */
  record NewUnit(
      @NotBlank @Size(max = 40) String name,
      @NotBlank @Size(max = 10) String symbol,
      @NotNull @Min(0) @Max(Unit.MAX_DECIMALS) Integer decimals) {}

  /**
   * What a unit becomes. Its decimals change only while nothing is stored in it.
   *
   * @param archived true hides it from pickers; what is stored in it keeps it
   */
  record UnitChange(
      @NotBlank @Size(max = 40) String name,
      @NotBlank @Size(max = 10) String symbol,
      @NotNull @Min(0) @Max(Unit.MAX_DECIMALS) Integer decimals,
      @NotNull Boolean archived) {}

  /**
   * One unit.
   *
   * @param inUse whether an SKU, pack or barcode is kept in it; then its decimals can't change
   * @param version send it back as If-Match to change the unit
   */
  record UnitView(
      UUID id,
      String name,
      String symbol,
      int decimals,
      boolean archived,
      boolean inUse,
      long version) {

    static UnitView of(UnitInUse found) {
      Unit unit = found.unit();
      return new UnitView(
          unit.getId(),
          unit.getName(),
          unit.getSymbol(),
          unit.getDecimals(),
          unit.isArchived(),
          found.inUse(),
          unit.getVersion());
    }
  }

  /**
   * One pack of an SKU: {@code factor} of its base unit in one {@code unitId}, e.g. 1 box = 10.
   *
   * @param factor more than 0, with no more decimals than the base unit has
   */
  record Pack(
      @NotNull UUID unitId,
      @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 11, fraction = 3) BigDecimal factor) {}

  /**
   * An SKU's packs, replacing the ones it had.
   *
   * @param packs each unit once; empty for none
   */
  record ConversionsChange(@NotNull @Size(max = 20) List<@NotNull @Valid Pack> packs) {}

  /**
   * An SKU's base unit and its packs.
   *
   * @param version the SKU's: send it back as If-Match to change the packs
   */
  record ConversionsView(UUID skuId, UUID baseUnitId, List<Pack> packs, long version) {

    static ConversionsView of(SkuConversions found) {
      return new ConversionsView(
          found.skuId(),
          found.baseUnitId(),
          found.packs().stream().map(p -> new Pack(p.unitId(), p.factor())).toList(),
          found.version());
    }
  }
}
