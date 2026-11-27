/**
 * Tax module.
 *
 * <p>The only place tax is computed (INV-07).
 *
 * <p>Owns tables: {@code tax_rate}, {@code tax_document}, {@code fiscal_submission}.
 *
 * <p>Other modules use it only through {@code TaxApi} in this package and its {@code events}
 * (INV-08). Everything under {@code internal} is private.
 */
@ApplicationModule(displayName = "Tax")
package com.devcity.retailos.tax;

import org.springframework.modulith.ApplicationModule;
