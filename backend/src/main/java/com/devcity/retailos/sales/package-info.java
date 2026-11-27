/**
 * Sales module.
 *
 * <p>A completed sale is a fact: never rejected, updated or deleted (INV-02).
 *
 * <p>Owns tables: {@code sale}, {@code sale_line}, {@code sale_line_allocation}, {@code
 * sale_return}, {@code sale_return_line}, {@code held_bill}, {@code receipt_registry}.
 *
 * <p>Other modules use it only through {@code SalesApi} in this package, its {@code events} and its
 * {@code spi} (INV-08). Everything under {@code internal} is private.
 */
@ApplicationModule(displayName = "Sales")
package com.devcity.retailos.sales;

import org.springframework.modulith.ApplicationModule;
