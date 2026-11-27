/**
 * Catalog module.
 *
 * <p>Products, SKUs, barcodes and units.
 *
 * <p>Owns tables: {@code product}, {@code sku}, {@code barcode}, {@code unit}, {@code
 * unit_conversion}, {@code category}, {@code brand}.
 *
 * <p>Other modules use it only through {@code CatalogApi} in this package and its {@code events}
 * (INV-08). Everything under {@code internal} is private.
 */
@ApplicationModule(displayName = "Catalog")
package com.devcity.retailos.catalog;

import org.springframework.modulith.ApplicationModule;
