/**
 * Inventory module.
 *
 * <p>Stock changes only through stock_movement inserts here (INV-04); FEFO allocation (INV-14).
 *
 * <p>Owns tables: {@code stock_location}, {@code batch}, {@code stock_movement}, {@code
 * stock_balance}, {@code stock_count}, {@code stock_exception}.
 *
 * <p>Other modules use it only through {@code InventoryApi} in this package and its {@code events}
 * (INV-08). Everything under {@code internal} is private.
 */
@ApplicationModule(displayName = "Inventory")
package com.devcity.retailos.inventory;

import org.springframework.modulith.ApplicationModule;
