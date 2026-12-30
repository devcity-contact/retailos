package com.devcity.retailos.catalog.internal.repository;

import com.devcity.retailos.catalog.internal.model.Brand;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Brands of the current shop (DB-12's example of a Spring Data JPA repository). It never filters by
 * tenant: row-level security shows only the shop the transaction is set to (TNT-02, INV-01).
 */
public interface BrandRepository extends JpaRepository<Brand, UUID> {

  /** The brands to offer in lists and pickers: not archived, by name. */
  List<Brand> findByArchivedAtIsNullOrderByName();

  /** Every brand, archived ones too, by name (CATL-01). */
  List<Brand> findAllByOrderByName();

  /** Whether another brand already has this name, in any case (CATL-01). */
  boolean existsByNameIgnoreCaseAndIdNot(String name, UUID id);
}
