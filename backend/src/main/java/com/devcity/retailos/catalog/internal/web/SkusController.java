package com.devcity.retailos.catalog.internal.web;

import com.devcity.retailos.catalog.internal.model.Sku;
import com.devcity.retailos.catalog.internal.service.BarcodeService;
import com.devcity.retailos.catalog.internal.service.SkuService;
import com.devcity.retailos.catalog.internal.web.ProductsController.NewSku;
import com.devcity.retailos.catalog.internal.web.ProductsController.SkuView;
import com.devcity.retailos.platform.web.ETags;
import com.devcity.retailos.platform.web.ExpectedVersion;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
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
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * A product's variants (CATL-04, screen A-21): added, with a first barcode if given (CATL-05), and
 * changed with {@code catalog.edit}. They are read with their product ({@code GET
 * /api/v1/products/{id}}).
 */
@RestController
class SkusController {

  private final SkuService skus;
  private final BarcodeService barcodes;

  SkusController(SkuService skus, BarcodeService barcodes) {
    this.skus = skus;
    this.barcodes = barcodes;
  }

  @PostMapping(
      path = "/api/v1/products/{id}/skus",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(CategoriesController.EDIT)
  @ResponseStatus(HttpStatus.CREATED)
  public ResponseEntity<SkuView> addSku(@PathVariable UUID id, @Valid @RequestBody NewSku request) {
    Sku made = skus.add(id, request.baseUnitId(), request.details(), request.newBarcode());
    return ResponseEntity.created(URI.create("/api/v1/skus/" + made.getId()))
        .eTag(ETags.of(made.getVersion()))
        .body(view(made));
  }

  @PutMapping(
      path = "/api/v1/skus/{id}",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(CategoriesController.EDIT)
  public ResponseEntity<SkuView> changeSku(
      @PathVariable UUID id,
      @RequestHeader(HttpHeaders.IF_MATCH) ExpectedVersion expected,
      @Valid @RequestBody SkuChange request) {
    Sku changed =
        skus.change(
            id,
            expected,
            new Sku.Details(
                request.skuCode(),
                request.variantLabel(),
                request.soldByWeight(),
                request.reorderLevel()),
            request.archived());
    return ETags.ok(view(changed), changed.getVersion());
  }

  private SkuView view(Sku sku) {
    return SkuView.of(sku, barcodes.forSkus(List.of(sku.getId())).get(sku.getId()));
  }

  /**
   * What an SKU becomes; its base unit never changes.
   *
   * @param archived true hides it from pickers and the register; a product keeps at least one
   *     active SKU
   */
  record SkuChange(
      @NotBlank @Size(max = 40) String skuCode,
      @Size(max = 60) String variantLabel,
      @NotNull Boolean soldByWeight,
      @DecimalMin("0") @Digits(integer = 11, fraction = 3) BigDecimal reorderLevel,
      @NotNull Boolean archived) {}
}
