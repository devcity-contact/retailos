package com.devcity.retailos.catalog.internal.repository;

import com.devcity.retailos.catalog.internal.model.Sku;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** SKUs of the current shop (CATL-03); row-level security keeps them to it (INV-01). */
public interface SkuRepository extends JpaRepository<Sku, UUID> {

  /** A product's SKUs, archived ones too, by code. */
  List<Sku> findByProductIdOrderBySkuCode(UUID productId);

  /** The SKUs of these products, by code. */
  List<Sku> findByProductIdInOrderBySkuCode(Collection<UUID> productIds);

  /** Whether an SKU already has this code, in any case: codes are unique in a shop. */
  boolean existsBySkuCodeIgnoreCase(String skuCode);

  /** Whether another SKU already has this code, in any case. */
  boolean existsBySkuCodeIgnoreCaseAndIdNot(String skuCode, UUID id);

  /** How many of the product's SKUs are active. */
  long countByProductIdAndArchivedAtIsNull(UUID productId);
}
