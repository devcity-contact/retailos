package com.devcity.retailos.catalog.internal.web;

import com.devcity.retailos.catalog.internal.model.Barcode;
import com.devcity.retailos.catalog.internal.model.Product;
import com.devcity.retailos.catalog.internal.service.BarcodeService;
import com.devcity.retailos.catalog.internal.service.BarcodeService.Match;
import com.devcity.retailos.catalog.internal.service.BarcodeService.Scan;
import com.devcity.retailos.catalog.internal.service.BarcodeService.ScanKind;
import com.devcity.retailos.catalog.internal.web.ProductsController.BarcodeRequest;
import com.devcity.retailos.catalog.internal.web.ProductsController.BarcodeView;
import com.devcity.retailos.catalog.internal.web.ProductsController.SkuView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.net.URI;
import java.time.LocalDate;
import java.util.Map;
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
 * catalog, offline. A whole scan, a GS1 2D code or a scale's label, is read with {@link #readScan}
 * (CATL-06).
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
   * Reads a whole scan and finds what it is (CATL-06, F-101, F-204, F-704): a barcode the shop has,
   * a GS1 2D code with its batch and expiry, or a scale's label with the weight or price. A POST
   * because a GS1 code holds a group separator, which can't go in a URL; it changes nothing.
   */
  @PostMapping(
      path = "/api/v1/barcodes/read",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(UnitsController.READ)
  public ScanView readScan(@Valid @RequestBody ScanRequest request) {
    return ScanView.of(barcodes.read(request.data()));
  }

  /**
   * A scan to read.
   *
   * @param data as the scanner sent it: a barcode; a GS1 element string, raw (a {@code ]d2}, {@code
   *     ]Q3} or {@code ]C1} prefix, group separators between fields) or written with brackets; or a
   *     scale's 12- or 13-digit label
   */
  record ScanRequest(@NotBlank @Size(max = 200) String data) {}

  /**
   * What a scan holds and finds.
   *
   * @param code what was looked up: the barcode, the GTIN (empty for a GS1 code without one) or the
   *     scale label's PLU
   * @param ais every field of a GS1 code by its application identifier, as written; empty otherwise
   * @param expiry AI 17: day 00 is the month's last day
   * @param quantity a weight label's weight, in the SKU's unit (kg), a decimal string
   * @param price a price label's amount, a decimal string
   * @param match what the code finds; empty when the shop has no such code
   */
  record ScanView(
      ScanKind kind,
      String code,
      String gtin,
      String batch,
      LocalDate expiry,
      String serial,
      Map<String, String> ais,
      BigDecimal quantity,
      BigDecimal price,
      BarcodeMatchView match) {

    static ScanView of(Scan scan) {
      var gs1 = scan.gs1();
      return new ScanView(
          scan.kind(),
          scan.code(),
          gs1 == null ? null : gs1.gtin(),
          gs1 == null ? null : gs1.batch(),
          gs1 == null ? null : gs1.expiry(),
          gs1 == null ? null : gs1.serial(),
          gs1 == null ? Map.of() : gs1.ais(),
          scan.quantity(),
          scan.price(),
          scan.match() == null ? null : BarcodeMatchView.of(scan.match()));
    }
  }

  /**
   * What a scanned code finds.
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
