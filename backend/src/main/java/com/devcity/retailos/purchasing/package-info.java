/**
 * Purchasing module.
 *
 * <p>Suppliers and goods receipts.
 *
 * <p>Owns tables: {@code supplier}, {@code goods_receipt}, {@code goods_receipt_line}.
 *
 * <p>Other modules use it only through {@code PurchasingApi} in this package and its {@code events}
 * (INV-08). Everything under {@code internal} is private.
 */
@ApplicationModule(displayName = "Purchasing")
package com.devcity.retailos.purchasing;

import org.springframework.modulith.ApplicationModule;
