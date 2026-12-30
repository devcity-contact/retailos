package com.devcity.retailos.catalog.internal.web;

import com.devcity.retailos.catalog.internal.model.Category;
import com.devcity.retailos.catalog.internal.service.CategoryService;
import com.devcity.retailos.platform.web.ETags;
import com.devcity.retailos.platform.web.ExpectedVersion;
import com.devcity.retailos.platform.web.NotVersioned;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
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
 * The category tree, for screen A-22 and the product editor (CATL-01). Someone who edits the
 * catalog or its prices, or receives stock, in any branch reads it; changing it needs {@code
 * catalog.edit}. The catalog is the shop's, the same in every branch.
 */
@RestController
class CategoriesController {

  static final String READ =
      "hasPermission('any', 'catalog.edit') or hasPermission('any', 'price.edit')"
          + " or hasPermission('any', 'stock.receive')";
  static final String EDIT = "hasPermission('any', 'catalog.edit')";
  static final String COLOUR = "^#[0-9A-Fa-f]{6}$";

  private final CategoryService categories;

  CategoriesController(CategoryService categories) {
    this.categories = categories;
  }

  /**
   * @param archived true to include archived categories
   */
  @GetMapping(path = "/api/v1/categories", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(READ)
  public List<CategoryView> listCategories(
      @RequestParam(name = "archived", defaultValue = "false") boolean archived) {
    return categories.tree(archived).stream().map(CategoryView::of).toList();
  }

  @PostMapping(
      path = "/api/v1/categories",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(EDIT)
  @ResponseStatus(HttpStatus.CREATED)
  public ResponseEntity<CategoryView> addCategory(@Valid @RequestBody NewCategory request) {
    Category made = categories.add(request.name(), request.parentId(), request.colour());
    return ResponseEntity.created(URI.create("/api/v1/categories/" + made.getId()))
        .eTag(ETags.of(made.getVersion()))
        .body(CategoryView.of(made));
  }

  @PutMapping(
      path = "/api/v1/categories/{id}",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(EDIT)
  public ResponseEntity<CategoryView> changeCategory(
      @PathVariable UUID id,
      @RequestHeader(HttpHeaders.IF_MATCH) ExpectedVersion expected,
      @Valid @RequestBody CategoryChange request) {
    Category changed =
        categories.change(
            id, expected, request.name(), request.parentId(), request.colour(), request.archived());
    return ETags.ok(CategoryView.of(changed), changed.getVersion());
  }

  /** The register's category buttons follow the new order once it syncs (SYNC tasks). */
  @PutMapping(path = "/api/v1/categories/order", consumes = MediaType.APPLICATION_JSON_VALUE)
  @NotVersioned(
      "A new order replaces the old one whole and must name every active sibling, so a category"
          + " someone else added or moved is refused, never lost")
  @PreAuthorize(EDIT)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void orderCategories(@Valid @RequestBody CategoryOrder request) {
    categories.reorder(request.parentId(), request.ids());
  }

  /**
   * A new category, at the end of its siblings.
   *
   * @param parentId a top-level category to put it under; empty for a top-level one
   * @param colour its register button's, like #1E88E5; empty for the default
   */
  record NewCategory(
      @NotBlank @Size(max = 60) String name,
      UUID parentId,
      @Pattern(regexp = COLOUR) String colour) {}

  /**
   * What a category becomes. A new parent puts it at the end of its new siblings.
   *
   * @param parentId a top-level category, or empty for the top level
   * @param archived true hides it from lists, pickers and the register; its products keep it
   */
  record CategoryChange(
      @NotBlank @Size(max = 60) String name,
      UUID parentId,
      @Pattern(regexp = COLOUR) String colour,
      @NotNull Boolean archived) {}

  /**
   * A new order for the active categories under one parent.
   *
   * @param parentId whose subcategories; empty for the top level
   * @param ids every active category there, each once, in the new order
   */
  record CategoryOrder(UUID parentId, @NotNull @Size(max = 500) List<@NotNull UUID> ids) {}

  /**
   * One category.
   *
   * @param parentId empty for a top-level category
   * @param sortOrder its place among its siblings, from 0
   * @param colour its register button's, like #1E88E5; empty for the default
   * @param version send it back as If-Match to change the category
   */
  record CategoryView(
      UUID id,
      UUID parentId,
      String name,
      int sortOrder,
      String colour,
      boolean archived,
      long version) {

    static CategoryView of(Category category) {
      return new CategoryView(
          category.getId(),
          category.getParentId(),
          category.getName(),
          category.getSortOrder(),
          category.getColour(),
          category.isArchived(),
          category.getVersion());
    }
  }
}
