package com.devcity.retailos.catalog.internal.web;

import com.devcity.retailos.catalog.internal.model.Product;
import com.devcity.retailos.catalog.internal.service.ProductImageService;
import com.devcity.retailos.catalog.internal.web.ProductsController.ImageView;
import com.devcity.retailos.platform.error.InvalidField;
import com.devcity.retailos.platform.error.InvalidRequestException;
import com.devcity.retailos.platform.storage.FileStorage;
import java.io.IOException;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * A product's image (CATL-08, A-21): uploaded and removed with {@code catalog.edit}. It is read
 * with the product ({@code GET /api/v1/products/{id}}), whose {@code image.url} is a signed link
 * that lasts {@link FileStorage#LINK_LIFETIME}: the permission is checked there, before the link is
 * made.
 */
@RestController
class ProductImagesController {

  private final ProductImageService images;

  ProductImagesController(ProductImageService images) {
    this.images = images;
  }

  /**
   * Replaces the product's image: a PNG or JPEG, up to 5 MB and 4000 pixels a side, stored scaled
   * down to fit 1024 × 1024 without its metadata. The product's version goes up.
   *
   * @param file the image, as a multipart form field
   */
  @PostMapping(
      path = "/api/v1/products/{id}/image",
      consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(CategoriesController.EDIT)
  public ImageView uploadProductImage(
      @PathVariable UUID id, @RequestParam("file") MultipartFile file) throws IOException {
    if (file.isEmpty()) {
      throw new InvalidRequestException("file", InvalidField.REQUIRED);
    }
    Product.Image image = images.upload(id, file.getBytes());
    return ImageView.of(image, images.link(id, image).toString());
  }

  /** Takes the image off the product; 204 for a product without one too. */
  @DeleteMapping(path = "/api/v1/products/{id}/image")
  @PreAuthorize(CategoriesController.EDIT)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void removeProductImage(@PathVariable UUID id) {
    images.remove(id);
  }
}
