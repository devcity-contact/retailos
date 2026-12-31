package com.devcity.retailos.catalog.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.catalog.internal.model.Product;
import com.devcity.retailos.catalog.internal.repository.ProductRepository;
import com.devcity.retailos.platform.error.CommonError;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.error.InvalidField;
import com.devcity.retailos.platform.error.InvalidRequestException;
import com.devcity.retailos.platform.image.UploadedImage;
import com.devcity.retailos.platform.storage.FileStorage;
import java.net.URI;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * A product's image (CATL-08, F-002, security.html#appsec): a PNG or JPEG photo of the pack, shown
 * in the admin app and, with the catalog sync, on the register. One per product.
 *
 * <p>Up to 5 MB and 4000 pixels a side as uploaded, a phone's photo; checked by its first bytes and
 * header, then re-encoded and scaled down to fit 1024 × 1024 ({@link UploadedImage}), so only its
 * pixels are kept. It is stored in the shop's file storage (CATL-07) under a key with its hash, and
 * read only through a 5-minute signed link that comes with the product, for whoever may read it.
 */
@Service
public class ProductImageService {

  static final int MAX_UPLOAD_BYTES = 5 * 1024 * 1024;
  static final int MAX_UPLOAD_SIDE = 4000;
  static final int STORED_SIDE = 1024;

  private final ProductRepository products;
  private final FileStorage storage;
  private final AuditApi audit;
  private final CatalogEvents events;

  public ProductImageService(
      ProductRepository products, FileStorage storage, AuditApi audit, CatalogEvents events) {
    this.products = products;
    this.storage = storage;
    this.audit = audit;
    this.events = events;
  }

  /**
   * Shows the uploaded image on the product from now on, re-encoded, audited with its type, size
   * and hash; the image it replaces is removed from storage once this is committed.
   *
   * @throws DomainException {@code 404 REQ-001} for a product the shop doesn't have
   * @throws InvalidRequestException {@code VAL-001} on {@code file}: {@code TOO_BIG} over 5 MB or
   *     4000 pixels a side; {@code IMAGE_TYPE} for anything but a readable PNG or JPEG
   */
  @Transactional
  public Product.Image upload(UUID productId, byte[] content) {
    Product product =
        products.findById(productId).orElseThrow(() -> new DomainException(CommonError.NOT_FOUND));
    if (content.length > MAX_UPLOAD_BYTES) {
      throw new InvalidRequestException("file", InvalidField.TOO_BIG, "5 MB");
    }
    String type = UploadedImage.typeOf(content);
    UploadedImage.checkSize(content, type, MAX_UPLOAD_SIDE);
    byte[] clean = UploadedImage.reencode(content, type, STORED_SIDE);
    if (clean.length > MAX_UPLOAD_BYTES) {
      throw new InvalidRequestException("file", InvalidField.TOO_BIG, "5 MB");
    }
    Product.Image image = new Product.Image(type, UploadedImage.sha256(clean), clean.length);
    Optional<Product.Image> before = product.image();
    storage.put(image.key(productId), clean, type);
    product.showImage(image);
    events.productChanged(products.saveAndFlush(product));
    before
        .filter(old -> !old.key(productId).equals(image.key(productId)))
        .ifPresent(old -> deleteAfterCommit(old.key(productId)));
    audit.record(
        AuditEntry.of("product.image_changed", "product", productId)
            .before(before.map(ProductImageService::state).orElse(null))
            .after(state(image)));
    return image;
  }

  /**
   * Takes the product's image off it, audited; the file is removed from storage once this is
   * committed. Nothing happens to a product without one.
   *
   * @throws DomainException {@code 404 REQ-001} for a product the shop doesn't have
   */
  @Transactional
  public void remove(UUID productId) {
    Product product =
        products.findById(productId).orElseThrow(() -> new DomainException(CommonError.NOT_FOUND));
    Optional<Product.Image> before = product.image();
    if (before.isEmpty()) {
      return;
    }
    product.showImage(null);
    events.productChanged(products.saveAndFlush(product));
    deleteAfterCommit(before.get().key(productId));
    audit.record(
        AuditEntry.of("product.image_removed", "product", productId).before(state(before.get())));
  }

  /**
   * A link that opens the product's image for 5 minutes; empty for a product without one. Only for
   * a caller already allowed to read the product.
   */
  public Optional<URI> link(Product product) {
    return product.image().map(image -> storage.link(image.key(product.getId())));
  }

  /** A link that opens this image of the product for 5 minutes, as {@link #link(Product)}. */
  public URI link(UUID productId, Product.Image image) {
    return storage.link(image.key(productId));
  }

  private void deleteAfterCommit(String key) {
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            storage.delete(key);
          }
        });
  }

  private static Map<String, Object> state(Product.Image image) {
    return Map.of(
        "contentType", image.type(), "sizeBytes", image.sizeBytes(), "sha256", image.sha256());
  }
}
