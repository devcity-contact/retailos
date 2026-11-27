/**
 * Pricing module.
 *
 * <p>Price lists and discount rules.
 *
 * <p>Owns tables: {@code price_list}, {@code price_list_item}, {@code discount_rule}.
 *
 * <p>Other modules use it only through {@code PricingApi} in this package and its {@code spi}
 * (INV-08). Everything under {@code internal} is private.
 */
@ApplicationModule(displayName = "Pricing")
package com.devcity.retailos.pricing;

import org.springframework.modulith.ApplicationModule;
