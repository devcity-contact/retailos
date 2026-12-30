package com.devcity.retailos.tax;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * What other modules may ask the Tax module (INV-08) about the current shop's tax rates; row-level
 * security shows only that shop's (INV-01). Working out tax stays here (INV-07, TAXR-02).
 */
public interface TaxApi {

  /** Every tax rate of the shop, by name, then newest first. */
  List<TaxRateInfo> rates();

  /** One tax rate of the shop; empty for one it doesn't have. */
  Optional<TaxRateInfo> rate(UUID id);
}
