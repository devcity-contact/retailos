package com.devcity.retailos.tax;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One of the shop's tax rates (dd:tax_rate), as other modules see it: a product points to one
 * (INV-07: only the Tax module works out tax from it).
 *
 * @param rate a percentage, e.g. 18.0000
 * @param validTo empty while current
 */
public record TaxRateInfo(
    UUID id, String name, BigDecimal rate, LocalDate validFrom, LocalDate validTo) {

  /** Whether it applies on {@code day}. */
  public boolean appliesOn(LocalDate day) {
    return !validFrom.isAfter(day) && (validTo == null || !validTo.isBefore(day));
  }
}
