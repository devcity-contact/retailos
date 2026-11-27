/**
 * Cash module.
 *
 * <p>Cash sessions (shifts), cash in and out, counts.
 *
 * <p>Owns tables: {@code cash_session}, {@code cash_movement}, {@code cash_count}.
 *
 * <p>Other modules use it only through {@code CashApi} in this package and its {@code events}
 * (INV-08). Everything under {@code internal} is private.
 */
@ApplicationModule(displayName = "Cash")
package com.devcity.retailos.cash;

import org.springframework.modulith.ApplicationModule;
