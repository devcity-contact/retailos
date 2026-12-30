package com.devcity.retailos.catalog.internal.web;

import com.devcity.retailos.catalog.internal.model.Barcode;
import com.devcity.retailos.catalog.internal.model.Product;
import com.devcity.retailos.catalog.internal.service.BarcodeService;
import com.devcity.retailos.catalog.internal.service.BarcodeService.Match;
import com.devcity.retailos.catalog.internal.web.ProductsController.BarcodeRequest;
import com.devcity.retailos.catalog.internal.web.ProductsController.BarcodeView;
import com.devcity.retailos.catalog.internal.web.ProductsController.SkuView;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Barcodes (CATL-05, F-101): added to and removed from an SKU in the product editor (A-21) with
 * {@code catalog.edit}, and looked up by whoever reads products ({@link UnitsController#READ}), as
 * goods receiving (A-42) does when it scans a pack. Registers find codes in their own copy of the
 * catalog, offline.
 */
@RestController
class BarcodesController {

  private final BarcodeService barcodes;

  BarcodesController(BarcodeService barcodes) {
    this.barcodes = barcodes;
  }

  @PostMapping(
      path = "/api/v1/skus/{id}/barcodes",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(CategoriesController.EDIT)
  @ResponseStatus(HttpStatus.CREATED)
  public ResponseEntity<BarcodeView> addBarcode(
      @PathVariable UUID id, @Valid @RequestBody BarcodeRequest request) {
    Barcode made = barcodes.add(id, request.newBarcode());
    return ResponseEntity.created(URI.create("/api/v1/barcodes/" + made.getCode()))
        .body(BarcodeView.of(made));
  }

  /**
   * @param code as stored, which is how the SKU's barcodes list it
   */
  @DeleteMapping(path = "/api/v1/skus/{id}/barcodes/{code}")
  @PreAuthorize(CategoriesController.EDIT)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void removeBarcode(@PathVariable UUID id, @PathVariable String code) {
    barcodes.remove(id, code);
  }

  /**
   * @param code as scanned or typed; an EAN-13, a 12-digit UPC-A and a GTIN-14 of the same product
   *     find the same barcode
   */
  @GetMapping(path = "/api/v1/barcodes/{code}", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(UnitsController.READ)
  public BarcodeMatchView findBarcode(@PathVariable String code) {
    return BarcodeMatchView.of(barcodes.find(code));
  }

  /**
   * What a scanned code finds. The GS1 parts of a whole 2D code (batch, expiry) come with CATL-06.
   *
   * @param barcode the barcode found, as stored
   * @param productArchived true when the product is archived: it is no longer sold or received
   * @param sku the SKU it finds, with all its barcodes; its {@code archived} says whether it is
   */
  record BarcodeMatchView(
      BarcodeView barcode,
      UUID productId,
      String productName,
      String productNameSi,
      String productNameTa,
      boolean batchTracked,
      boolean productArchived,
      SkuView sku) {

    static BarcodeMatchView of(Match match) {
      Product product = match.product();
      return new BarcodeMatchView(
          BarcodeView.of(match.barcode()),
          product.getId(),
          product.getName(),
          product.details().nameSi(),
          product.details().nameTa(),
          product.details().batchTracked(),
          product.isArchived(),
          SkuView.of(match.sku(), match.skuBarcodes()));
    }
  }
}
