package com.devcity.retailos.catalog.internal.repository;

import com.devcity.retailos.catalog.internal.model.Unit;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.NativeQuery;

/**
 * Units of the current shop (CATL-02). Like the other catalog repositories it never filters by
 * tenant: row-level security shows only the shop the transaction is set to (TNT-02, INV-01).
 */
public interface UnitRepository extends JpaRepository<Unit, UUID> {

  /** Every unit, archived ones too, by name. */
  List<Unit> findAllByOrderByName();

  /** Whether another unit already has this name, in any case. */
  boolean existsByNameIgnoreCaseAndIdNot(String name, UUID id);

  /**
   * The units something is stored in: an SKU's base unit, a pack in its conversions, or a barcode's
   * unit. Such a unit keeps its decimals.
   */
  @NativeQuery(
      "select base_unit_id from sku union select unit_id from unit_conversion"
          + " union select unit_id from barcode where unit_id is not null")
  List<UUID> inUse();
}
