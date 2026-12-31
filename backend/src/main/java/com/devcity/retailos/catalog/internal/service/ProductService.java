package com.devcity.retailos.catalog.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.catalog.internal.model.Barcode;
import com.devcity.retailos.catalog.internal.model.Category;
import com.devcity.retailos.catalog.internal.model.Product;
import com.devcity.retailos.catalog.internal.model.ProductFilter;
import com.devcity.retailos.catalog.internal.model.ProductRow;
import com.devcity.retailos.catalog.internal.model.Sku;
import com.devcity.retailos.catalog.internal.repository.BrandRepository;
import com.devcity.retailos.catalog.internal.repository.CategoryRepository;
import com.devcity.retailos.catalog.internal.repository.ProductRepository;
import com.devcity.retailos.catalog.internal.repository.ProductSearchRepository;
import com.devcity.retailos.catalog.internal.repository.SkuRepository;
import com.devcity.retailos.catalog.internal.service.BarcodeService.NewBarcode;
import com.devcity.retailos.platform.error.CommonError;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.error.InvalidField;
import com.devcity.retailos.platform.error.InvalidRequestException;
import com.devcity.retailos.platform.paging.Page;
import com.devcity.retailos.platform.paging.PageParams;
import com.devcity.retailos.platform.paging.Sorting;
import com.devcity.retailos.platform.web.ExpectedVersion;
import com.devcity.retailos.tax.TaxApi;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The shop's products (CATL-03, screens A-20 and A-21): found by name, SKU code or barcode, made
 * with their first SKU, changed from the version read, and archived, never deleted. A product's
 * category and brand must be active, its tax rate one of the shop's (the Tax module's, INV-07), and
 * its first SKU's code unique in the shop and its unit active. Every change is audited.
 */
@Service
public class ProductService {

  /** How a product list can be sorted: by name, the default. */
  public static final Sorting<ProductRow> SORTING =
      Sorting.of(ProductRow.class)
          .field("name", "p.name", String.class, ProductRow::name)
          .tieBreaker("id", "p.id", UUID.class, ProductRow::id)
          .defaultSort("name");

  private final ProductRepository products;
  private final SkuRepository skus;
  private final ProductSearchRepository search;
  private final CategoryRepository categories;
  private final BrandRepository brands;
  private final SkuService skuRules;
  private final BarcodeService barcodes;
  private final TaxApi tax;
  private final AuditApi audit;
  private final Clock clock;
  private final CatalogEvents events;

  public ProductService(
      ProductRepository products,
      SkuRepository skus,
      ProductSearchRepository search,
      CategoryRepository categories,
      BrandRepository brands,
      SkuService skuRules,
      BarcodeService barcodes,
      TaxApi tax,
      AuditApi audit,
      Clock clock,
      CatalogEvents events) {
    this.products = products;
    this.skus = skus;
    this.search = search;
    this.categories = categories;
    this.brands = brands;
    this.skuRules = skuRules;
    this.barcodes = barcodes;
    this.tax = tax;
    this.audit = audit;
    this.clock = clock;
    this.events = events;
  }

  /** A product in a list, with its SKUs and their barcodes by SKU. */
  public record Listed(ProductRow product, List<Sku> skus, Map<UUID, List<Barcode>> barcodes) {}

  /** One product with its SKUs and their barcodes by SKU. */
  public record Found(Product product, List<Sku> skus, Map<UUID, List<Barcode>> barcodes) {}

  /**
   * The first SKU a new product is made with.
   *
   * @param barcode its first barcode; empty for none
   */
  public record FirstSku(UUID baseUnitId, Sku.Details details, NewBarcode barcode) {}

  @Transactional(readOnly = true)
  public Page<Listed> list(ProductFilter filter, PageParams params) {
    var query = SORTING.query(params);
    Page<ProductRow> page = query.page(search.page(filter, query));
    List<Sku> found =
        page.items().isEmpty()
            ? List.of()
            : skus.findByProductIdInOrderBySkuCode(
                page.items().stream().map(ProductRow::id).toList());
    Map<UUID, List<Sku>> byProduct =
        found.stream().collect(Collectors.groupingBy(Sku::getProductId));
    Map<UUID, List<Barcode>> codes = barcodes.forSkus(found.stream().map(Sku::getId).toList());
    return page.map(row -> new Listed(row, byProduct.getOrDefault(row.id(), List.of()), codes));
  }

  /**
   * @throws DomainException {@code 404 REQ-001}
   */
  @Transactional(readOnly = true)
  public Found get(UUID id) {
    Product product = find(id);
    List<Sku> found = skus.findByProductIdOrderBySkuCode(id);
    return new Found(product, found, barcodes.forSkus(found.stream().map(Sku::getId).toList()));
  }

  /**
   * Makes a product with its first SKU.
   *
   * @throws InvalidRequestException {@code INVALID} on {@code categoryId}, {@code brandId} or
   *     {@code taxRateId}; the first SKU's as {@link SkuService#check}, under {@code sku.}, and its
   *     barcode's as {@link BarcodeService#check}, under {@code sku.barcode.}
   */
  @Transactional
  public Found create(Product.Details details, FirstSku first) {
    List<InvalidField> invalid = check(details, null);
    invalid.addAll(skuRules.check("sku.", first.baseUnitId(), first.details(), null, true));
    if (first.barcode() != null) {
      invalid.addAll(barcodes.check("sku.barcode.", null, first.barcode()));
    }
    if (!invalid.isEmpty()) {
      throw new InvalidRequestException(invalid);
    }
    Product product = products.saveAndFlush(new Product(details));
    events.productChanged(product);
    Sku sku = skuRules.create(product.getId(), first.baseUnitId(), first.details(), "sku.");
    List<Barcode> codes =
        first.barcode() == null
            ? List.of()
            : List.of(barcodes.create(sku, first.barcode(), "sku.barcode."));
    Map<String, Object> after = state(product);
    after.put("sku", sku.getSkuCode());
    audit.record(AuditEntry.of("product.created", "product", product.getId()).after(after));
    return new Found(product, List.of(sku), Map.of(sku.getId(), codes));
  }

  /**
   * @throws DomainException {@code 404 REQ-001}, {@code 412 REQ-006}
   * @throws InvalidRequestException {@code INVALID} on {@code categoryId}, {@code brandId} or
   *     {@code taxRateId}
   */
  @Transactional
  public Found change(UUID id, ExpectedVersion expected, Product.Details details) {
    Product product = find(id);
    expected.check(product.getVersion());
    List<InvalidField> invalid = check(details, product.details());
    if (!invalid.isEmpty()) {
      throw new InvalidRequestException(invalid);
    }
    Map<String, Object> before = state(product);
    product.describe(details);
    Product changed = products.saveAndFlush(product);
    events.productChanged(changed);
    audit.record(
        AuditEntry.of("product.changed", "product", id).before(before).after(state(changed)));
    return get(id);
  }

  /**
   * Archives or restores a product.
   *
   * @throws DomainException {@code 404 REQ-001}
   */
  @Transactional
  public Found archive(UUID id, boolean archived) {
    Product product = find(id);
    if (product.isArchived() == archived) {
      return get(id);
    }
    if (archived) {
      product.archive(clock.instant());
    } else {
      product.restore();
    }
    events.productChanged(products.saveAndFlush(product));
    audit.record(
        AuditEntry.of(archived ? "product.archived" : "product.restored", "product", id)
            .after(Map.of("name", product.getName())));
    return get(id);
  }

  private Product find(UUID id) {
    return products.findById(id).orElseThrow(() -> new DomainException(CommonError.NOT_FOUND));
  }

  /**
   * The category, brand and tax rate must be the shop's and in use; one kept from before may stay
   * even if it has been archived since.
   */
  private List<InvalidField> check(Product.Details details, Product.Details before) {
    List<InvalidField> invalid = new ArrayList<>();
    boolean keptCategory = before != null && details.categoryId().equals(before.categoryId());
    if (!keptCategory
        && categories.findById(details.categoryId()).filter(c -> !c.isArchived()).isEmpty()) {
      invalid.add(InvalidField.of("categoryId", InvalidField.INVALID));
    }
    boolean keptBrand =
        details.brandId() == null || (before != null && details.brandId().equals(before.brandId()));
    if (!keptBrand && brands.findById(details.brandId()).filter(b -> !b.isArchived()).isEmpty()) {
      invalid.add(InvalidField.of("brandId", InvalidField.INVALID));
    }
    if (tax.rate(details.taxRateId()).isEmpty()) {
      invalid.add(InvalidField.of("taxRateId", InvalidField.INVALID));
    }
    return invalid;
  }

  private Map<String, Object> state(Product product) {
    Product.Details d = product.details();
    Map<String, Object> state = new LinkedHashMap<>();
    state.put("name", d.name());
    state.put("nameSi", d.nameSi() == null ? "" : d.nameSi());
    state.put("nameTa", d.nameTa() == null ? "" : d.nameTa());
    state.put("category", categories.findById(d.categoryId()).map(Category::getName).orElse(""));
    state.put(
        "brand",
        d.brandId() == null ? "" : brands.findById(d.brandId()).map(b -> b.getName()).orElse(""));
    state.put("taxRate", tax.rate(d.taxRateId()).map(r -> r.name()).orElse(""));
    state.put("batchTracked", d.batchTracked());
    return state;
  }
}
