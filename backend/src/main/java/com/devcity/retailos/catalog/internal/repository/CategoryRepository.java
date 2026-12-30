package com.devcity.retailos.catalog.internal.repository;

import com.devcity.retailos.catalog.internal.model.Category;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Categories of the current shop (CATL-01). Like {@link BrandRepository}, it never filters by
 * tenant: row-level security shows only the shop the transaction is set to (TNT-02, INV-01).
 */
public interface CategoryRepository extends JpaRepository<Category, UUID> {

  /** Every category, archived ones too, in the order of the register's buttons, then by name. */
  List<Category> findAllByOrderBySortOrderAscNameAsc();

  /** The top-level categories, archived ones too, in order. */
  List<Category> findByParentIdIsNullOrderBySortOrderAscNameAsc();

  /** The categories directly under a parent, archived ones too, in order. */
  List<Category> findByParentIdOrderBySortOrderAscNameAsc(UUID parent);

  /** The categories directly under a parent, or at the top for {@code null}. */
  default List<Category> children(UUID parent) {
    return parent == null
        ? findByParentIdIsNullOrderBySortOrderAscNameAsc()
        : findByParentIdOrderBySortOrderAscNameAsc(parent);
  }

  /** Whether any category, archived or not, sits under this one. */
  boolean existsByParentId(UUID parent);

  /** Whether an active category sits under this one. */
  boolean existsByParentIdAndArchivedAtIsNull(UUID parent);
}
