package com.devcity.retailos.catalog.internal.model;

import com.devcity.retailos.platform.persistence.TenantEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * What the shop sells (dd:product, CATL-03, screens A-20 and A-21): its names in English, Sinhala
 * and Tamil, its category, brand and tax rate, and whether its stock is kept per batch. Its SKUs
 * ({@link Sku}) are the sellable variants. A product that has been sold is archived, never deleted:
 * past sales keep pointing to it (INV-02).
 */
@Entity
@Table(name = "product")
public class Product extends TenantEntity {

  @Column(name = "category_id", nullable = false)
  private UUID categoryId;

  @Column(name = "brand_id")
  private UUID brandId;

  @Column(name = "name", nullable = false)
  private String name;

  @Column(name = "name_si")
  private String nameSi;

  @Column(name = "name_ta")
  private String nameTa;

  @Column(name = "batch_tracked", nullable = false)
  private boolean batchTracked;

  @Column(name = "tax_rate_id", nullable = false)
  private UUID taxRateId;

  @Column(name = "archived_at", columnDefinition = "timestamptz")
  private Instant archivedAt;

  @Column(name = "image_type")
  private String imageType;

  @Column(name = "image_sha256")
  private String imageSha256;

  @Column(name = "image_size")
  private Integer imageSize;

  /** For Hibernate. */
  protected Product() {}

  public Product(Details details) {
    set(details);
  }

  /** What a person sets on a product. */
  public record Details(
      String name,
      String nameSi,
      String nameTa,
      UUID categoryId,
      UUID brandId,
      UUID taxRateId,
      boolean batchTracked) {}

  public void describe(Details details) {
    set(details);
  }

  private void set(Details details) {
    this.name = required(details.name());
    this.nameSi = optional(details.nameSi());
    this.nameTa = optional(details.nameTa());
    this.categoryId = Objects.requireNonNull(details.categoryId(), "categoryId");
    this.brandId = details.brandId();
    this.taxRateId = Objects.requireNonNull(details.taxRateId(), "taxRateId");
    this.batchTracked = details.batchTracked();
  }

  public Details details() {
    return new Details(name, nameSi, nameTa, categoryId, brandId, taxRateId, batchTracked);
  }

  public String getName() {
    return name;
  }

  public boolean isArchived() {
    return archivedAt != null;
  }

  /** Hides it from lists, search and the register; past sales keep it. */
  public void archive(Instant at) {
    if (archivedAt == null) {
      archivedAt = Objects.requireNonNull(at, "at");
    }
  }

  public void restore() {
    archivedAt = null;
  }

  /**
   * Its image in file storage (CATL-08); empty for none.
   *
   * @param type {@code image/png} or {@code image/jpeg}
   * @param sha256 of the stored bytes, part of its key
   */
  public record Image(String type, String sha256, int sizeBytes) {

    /** Where it is in the shop's file storage. */
    public String key(UUID productId) {
      return "products/" + productId + "/" + sha256 + (type.equals("image/png") ? ".png" : ".jpg");
    }
  }

  public Optional<Image> image() {
    return imageType == null
        ? Optional.empty()
        : Optional.of(new Image(imageType, imageSha256, imageSize));
  }

  /** Shows this image from now on; empty removes it. */
  public void showImage(Image image) {
    this.imageType = image == null ? null : image.type();
    this.imageSha256 = image == null ? null : image.sha256();
    this.imageSize = image == null ? null : image.sizeBytes();
  }

  private static String required(String text) {
    String trimmed = Objects.requireNonNull(text, "name").strip();
    if (trimmed.isEmpty()) {
      throw new IllegalArgumentException("A product needs a name");
    }
    return trimmed;
  }

  private static String optional(String text) {
    return text == null || text.isBlank() ? null : text.strip();
  }
}
