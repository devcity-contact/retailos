package com.devcity.retailos.catalog.internal.repository;

import com.devcity.retailos.catalog.internal.model.Product;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Products of the current shop (CATL-03). Row-level security shows only the shop the transaction is
 * set to (TNT-02, INV-01). Searching is {@link ProductSearchRepository}'s.
 */
public interface ProductRepository extends JpaRepository<Product, UUID> {}
