package com.devcity.retailos.catalog.internal.repository;

import com.devcity.retailos.catalog.internal.model.Barcode;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Barcodes of the current shop (CATL-05); row-level security keeps them to it (INV-01). */
public interface BarcodeRepository extends JpaRepository<Barcode, UUID> {

  /** The barcodes stored as any of these codes: at most one, codes being unique in a shop. */
  List<Barcode> findByCodeIn(Collection<String> codes);

  /** The barcodes of this type stored as any of these codes, e.g. a scale label's PLU. */
  List<Barcode> findByTypeAndCodeIn(Barcode.Type type, Collection<String> codes);

  /** These SKUs' barcodes, by code. */
  List<Barcode> findBySkuIdInOrderByCode(Collection<UUID> skuIds);

  Optional<Barcode> findBySkuIdAndCode(UUID skuId, String code);

  /** Whether any of the SKU's barcodes is on this pack. */
  boolean existsBySkuIdAndUnitId(UUID skuId, UUID unitId);
}
