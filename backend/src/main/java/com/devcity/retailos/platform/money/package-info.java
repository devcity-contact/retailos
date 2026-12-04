/**
 * Money and quantities (CORE-01, INV-03): {@link com.devcity.retailos.platform.money.Money} (scale
 * 4) and {@link com.devcity.retailos.platform.money.Quantity} (scale 3), both on {@code BigDecimal}
 * with {@code HALF_UP} rounding, never {@code double} or {@code float} (the ArchUnit rule
 * no-floating-point fails the build).
 *
 * <p>Rounding follows BR-03: work at 4 decimal places, round to cents for display and totals, and
 * to whole rupees for optional cash rounding. {@code shared/test-vectors/rounding.json} holds the
 * cases both the server and the register must agree on.
 */
package com.devcity.retailos.platform.money;
