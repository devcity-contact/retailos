/**
 * Payments module.
 *
 * <p>Payments and refunds. No card data anywhere (INV-11).
 *
 * <p>Owns tables: {@code payment}, {@code tender_type}, {@code refund_payment}.
 *
 * <p>Other modules use it only through {@code PaymentsApi} in this package and its {@code events}
 * (INV-08). Everything under {@code internal} is private.
 */
@ApplicationModule(displayName = "Payments")
package com.devcity.retailos.payments;

import org.springframework.modulith.ApplicationModule;
