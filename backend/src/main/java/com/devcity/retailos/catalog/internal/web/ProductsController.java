package com.devcity.retailos.catalog.internal.web;

import com.devcity.retailos.catalog.internal.model.Barcode;
import com.devcity.retailos.catalog.internal.model.Product;
import com.devcity.retailos.catalog.internal.model.ProductFilter;
import com.devcity.retailos.catalog.internal.model.ProductRow;
import com.devcity.retailos.catalog.internal.model.Sku;
import com.devcity.retailos.catalog.internal.service.BarcodeService.NewBarcode;
import com.devcity.retailos.catalog.internal.service.ProductImageService;
import com.devcity.retailos.catalog.internal.service.ProductService;
import com.devcity.retailos.catalog.internal.service.ProductService.FirstSku;
import com.devcity.retailos.catalog.internal.service.ProductService.Found;
import com.devcity.retailos.catalog.internal.service.ProductService.Listed;
import com.devcity.retailos.platform.paging.Page;
import com.devcity.retailos.platform.paging.PageParams;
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
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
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
 * Products, for the products list (A-20) and editor (A-21) (CATL-03). Read like the units ({@link
 * UnitsController#READ}): the catalog, prices and receiving all need them; changing them needs
 * {@code catalog.edit}.
 */
@RestController
@Validated
class ProductsController {

  private final ProductService products;
  private final ProductImageService images;

  ProductsController(ProductService products, ProductImageService images) {
    this.products = products;
    this.images = images;
  }

  /** The product as sent, with a fresh link to its image (CATL-08). */
  private ProductView view(Found found) {
    Product product = found.product();
    ImageView image =
        product
            .image()
            .flatMap(
                stored -> images.link(product).map(url -> ImageView.of(stored, url.toString())))
            .orElse(null);
    return ProductView.of(found, image);
  }

  /**
   * @param q part of a name (English, Sinhala or Tamil) or SKU code, or a whole barcode as stored
   * @param categoryId a category; a top-level one includes its subcategories
   * @param status ACTIVE (the default) or ARCHIVED
   */
  @GetMapping(path = "/api/v1/products", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(UnitsController.READ)
  public Page<ProductSummaryView> listProducts(
      @Valid @ParameterObject PageParams page,
      @RequestParam(required = false) @Size(max = 100) String q,
      @RequestParam(required = false) UUID categoryId,
      @RequestParam(required = false) UUID brandId,
      @RequestParam(required = false, defaultValue = "ACTIVE") Status status) {
    return products
        .list(new ProductFilter(q, categoryId, brandId, status == Status.ARCHIVED), page)
        .map(ProductSummaryView::of);
  }

  @PostMapping(
      path = "/api/v1/products",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(CategoriesController.EDIT)
  @ResponseStatus(HttpStatus.CREATED)
  public ResponseEntity<ProductView> createProduct(@Valid @RequestBody NewProduct request) {
    Found made =
        products.create(
            request.details(),
            new FirstSku(
                request.sku().baseUnitId(), request.sku().details(), request.sku().newBarcode()));
    return ResponseEntity.created(URI.create("/api/v1/products/" + made.product().getId()))
        .eTag(ETags.of(made.product().getVersion()))
        .body(view(made));
  }

  @GetMapping(path = "/api/v1/products/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(UnitsController.READ)
  public ResponseEntity<ProductView> getProduct(@PathVariable UUID id) {
    Found found = products.get(id);
    return ETags.ok(view(found), found.product().getVersion());
  }

  @PutMapping(
      path = "/api/v1/products/{id}",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(CategoriesController.EDIT)
  public ResponseEntity<ProductView> changeProduct(
      @PathVariable UUID id,
      @RequestHeader(HttpHeaders.IF_MATCH) ExpectedVersion expected,
      @Valid @RequestBody ProductChange request) {
    Found changed = products.change(id, expected, request.details());
    return ETags.ok(view(changed), changed.product().getVersion());
  }

  /** Never deleted: past sales keep pointing to it. */
  @PostMapping(path = "/api/v1/products/{id}/archive", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(CategoriesController.EDIT)
  public ResponseEntity<ProductView> archiveProduct(@PathVariable UUID id) {
    Found archived = products.archive(id, true);
    return ETags.ok(view(archived), archived.product().getVersion());
  }

  @PostMapping(path = "/api/v1/products/{id}/restore", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(CategoriesController.EDIT)
  public ResponseEntity<ProductView> restoreProduct(@PathVariable UUID id) {
    Found restored = products.archive(id, false);
    return ETags.ok(view(restored), restored.product().getVersion());
  }

  enum Status {
    ACTIVE,
    ARCHIVED
  }

  /**
   * A new product with its first SKU.
   *
   * @param nameSi the name in Sinhala; empty for none
   * @param nameTa the name in Tamil; empty for none
   * @param brandId empty for none
   * @param batchTracked true to keep stock per batch with an expiry date (pharmacy, grocery)
   */
  record NewProduct(
      @NotBlank @Size(max = 120) String name,
      @Size(max = 120) String nameSi,
      @Size(max = 120) String nameTa,
      @NotNull UUID categoryId,
      UUID brandId,
      @NotNull UUID taxRateId,
      @NotNull Boolean batchTracked,
      @NotNull @Valid NewSku sku) {

    Product.Details details() {
      return new Product.Details(
          name, nameSi, nameTa, categoryId, brandId, taxRateId, batchTracked);
    }
  }

  /**
   * A new SKU: a product's first, or a variant added to it.
   *
   * @param skuCode the shop's own code, e.g. MP-400; unique in the shop, whatever the case
   * @param variantLabel e.g. 400 g, 500 ml, Red; empty for none
   * @param baseUnitId the unit its stock is always kept in; it never changes
   * @param soldByWeight true when it is weighed, in a unit counted in decimals such as Kilogram
   * @param reorderLevel the stock, in the base unit, that raises a low-stock alert; empty for none
   * @param barcode its first barcode, on its base unit; empty for none
   */
  record NewSku(
      @NotBlank @Size(max = 40) String skuCode,
      @Size(max = 60) String variantLabel,
      @NotNull UUID baseUnitId,
      Boolean soldByWeight,
      @DecimalMin("0") @Digits(integer = 11, fraction = 3) BigDecimal reorderLevel,
      @Valid BarcodeRequest barcode) {

    Sku.Details details() {
      return new Sku.Details(
          skuCode, variantLabel, Boolean.TRUE.equals(soldByWeight), reorderLevel);
    }

    NewBarcode newBarcode() {
      return barcode == null ? null : barcode.newBarcode();
    }
  }

  /**
   * A barcode to add to an SKU.
   *
   * @param code as scanned or typed: an EAN-13 (or a 12-digit UPC-A), the GTIN of a GS1 2D code (8
   *     to 14 digits), a scale PLU (1 to 6 digits) or the shop's own code (letters, digits, dot,
   *     dash, underscore); GS1 numbers must have the right check digit
   * @param unitId the pack the barcode is on, one of the SKU's; empty for its base unit
   */
  record BarcodeRequest(
      @NotBlank @Size(max = 200) String code, @NotNull Barcode.Type type, UUID unitId) {

    NewBarcode newBarcode() {
      return new NewBarcode(code, type, unitId);
    }
  }

  /**
   * One of an SKU's barcodes.
   *
   * @param code as stored: an EAN-13 as 13 digits, a GS1 GTIN as 14
   * @param unitId the pack it is on; empty for the SKU's base unit
   */
  record BarcodeView(String code, Barcode.Type type, UUID unitId) {

    static BarcodeView of(Barcode barcode) {
      return new BarcodeView(barcode.getCode(), barcode.getType(), barcode.getUnitId());
    }
  }

  /** What a product becomes. */
  record ProductChange(
      @NotBlank @Size(max = 120) String name,
      @Size(max = 120) String nameSi,
      @Size(max = 120) String nameTa,
      @NotNull UUID categoryId,
      UUID brandId,
      @NotNull UUID taxRateId,
      @NotNull Boolean batchTracked) {

    Product.Details details() {
      return new Product.Details(
          name, nameSi, nameTa, categoryId, brandId, taxRateId, batchTracked);
    }
  }

  /**
   * One SKU of a product.
   *
   * @param reorderLevel the low-stock alert level in the base unit; empty for none
   * @param barcodes the codes that find it, by code
   * @param version send it back as If-Match to change the SKU
   */
  record SkuView(
      UUID id,
      String skuCode,
      String variantLabel,
      UUID baseUnitId,
      boolean soldByWeight,
      BigDecimal reorderLevel,
      boolean archived,
      List<BarcodeView> barcodes,
      long version) {

    static SkuView of(Sku sku, List<Barcode> barcodes) {
      return new SkuView(
          sku.getId(),
          sku.getSkuCode(),
          sku.getVariantLabel(),
          sku.getBaseUnitId(),
          sku.isSoldByWeight(),
          sku.getReorderLevel(),
          sku.isArchived(),
          barcodes.stream().map(BarcodeView::of).toList(),
          sku.getVersion());
    }
  }

  /**
   * One product with its SKUs.
   *
   * @param image its photo, with a link that lasts 5 minutes; empty for none (CATL-08)
   * @param version send it back as If-Match to change the product
   */
  record ProductView(
      UUID id,
      String name,
      String nameSi,
      String nameTa,
      UUID categoryId,
      UUID brandId,
      UUID taxRateId,
      boolean batchTracked,
      boolean archived,
      ImageView image,
      List<SkuView> skus,
      long version) {

    static ProductView of(Found found, ImageView image) {
      Product.Details d = found.product().details();
      return new ProductView(
          found.product().getId(),
          d.name(),
          d.nameSi(),
          d.nameTa(),
          d.categoryId(),
          d.brandId(),
          d.taxRateId(),
          d.batchTracked(),
          found.product().isArchived(),
          image,
          found.skus().stream()
              .map(s -> SkuView.of(s, found.barcodes().getOrDefault(s.getId(), List.of())))
              .toList(),
          found.product().getVersion());
    }
  }

  /**
   * A product's image (CATL-08).
   *
   * @param url opens it for 5 minutes, no token needed: show it as it is, read the product again
   *     for a new one
   * @param sha256 of the stored bytes: it changes with each new image
   */
  record ImageView(String url, String contentType, int sizeBytes, String sha256) {

    static ImageView of(Product.Image image, String url) {
      return new ImageView(url, image.type(), image.sizeBytes(), image.sha256());
    }
  }

  /** One product in a list, with its SKUs and their barcodes; prices come with their tasks. */
  record ProductSummaryView(
      UUID id,
      String name,
      String nameSi,
      String nameTa,
      UUID categoryId,
      UUID brandId,
      UUID taxRateId,
      boolean batchTracked,
      boolean archived,
      List<SkuView> skus,
      long version) {

    static ProductSummaryView of(Listed listed) {
      ProductRow p = listed.product();
      return new ProductSummaryView(
          p.id(),
          p.name(),
          p.nameSi(),
          p.nameTa(),
          p.categoryId(),
          p.brandId(),
          p.taxRateId(),
          p.batchTracked(),
          p.archived(),
          listed.skus().stream()
              .map(s -> SkuView.of(s, listed.barcodes().getOrDefault(s.getId(), List.of())))
              .toList(),
          p.version());
    }
  }
}
