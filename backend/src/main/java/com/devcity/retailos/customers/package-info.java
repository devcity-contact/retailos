/**
 * Customers module.
 *
 * <p>Customers and store credit.
 *
 * <p>Owns tables: {@code customer}, {@code credit_account}, {@code credit_ledger}.
 *
 * <p>Other modules use it only through {@code CustomersApi} in this package and its {@code events}
 * (INV-08). Everything under {@code internal} is private.
 */
@ApplicationModule(displayName = "Customers")
package com.devcity.retailos.customers;

import org.springframework.modulith.ApplicationModule;
