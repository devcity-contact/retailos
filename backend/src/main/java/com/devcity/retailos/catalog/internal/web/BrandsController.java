package com.devcity.retailos.catalog.internal.web;

import com.devcity.retailos.catalog.internal.model.Brand;
import com.devcity.retailos.catalog.internal.service.BrandService;
import com.devcity.retailos.platform.web.ETags;
import com.devcity.retailos.platform.web.ExpectedVersion;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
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
 * The shop's brands, for screen A-22 and the product editor (CATL-01). Read like the categories
 * ({@link CategoriesController#READ}); changing them needs {@code catalog.edit}.
 */
@RestController
class BrandsController {

  private final BrandService brands;

  BrandsController(BrandService brands) {
    this.brands = brands;
  }

  /**
   * @param archived true to include archived brands
   */
  @GetMapping(path = "/api/v1/brands", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(CategoriesController.READ)
  public List<BrandView> listBrands(
      @RequestParam(name = "archived", defaultValue = "false") boolean archived) {
    return brands.brands(archived).stream().map(BrandView::of).toList();
  }

  @PostMapping(
      path = "/api/v1/brands",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(CategoriesController.EDIT)
  @ResponseStatus(HttpStatus.CREATED)
  public ResponseEntity<BrandView> addBrand(@Valid @RequestBody NewBrand request) {
    Brand made = brands.add(request.name());
    return ResponseEntity.created(URI.create("/api/v1/brands/" + made.getId()))
        .eTag(ETags.of(made.getVersion()))
        .body(BrandView.of(made));
  }

  @PutMapping(
      path = "/api/v1/brands/{id}",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(CategoriesController.EDIT)
  public ResponseEntity<BrandView> changeBrand(
      @PathVariable UUID id,
      @RequestHeader(HttpHeaders.IF_MATCH) ExpectedVersion expected,
      @Valid @RequestBody BrandChange request) {
    Brand changed = brands.change(id, expected, request.name(), request.archived());
    return ETags.ok(BrandView.of(changed), changed.getVersion());
  }

  /** A new brand; its name is unique in the shop, whatever the case. */
  record NewBrand(@NotBlank @Size(max = 100) String name) {}

  /**
   * What a brand becomes.
   *
   * @param archived true hides it from lists and pickers; its products keep it
   */
  record BrandChange(@NotBlank @Size(max = 100) String name, @NotNull Boolean archived) {}

  /**
   * One brand.
   *
   * @param version send it back as If-Match to change the brand
   */
  record BrandView(UUID id, String name, boolean archived, long version) {

    static BrandView of(Brand brand) {
      return new BrandView(brand.getId(), brand.getName(), brand.isArchived(), brand.getVersion());
    }
  }
}
