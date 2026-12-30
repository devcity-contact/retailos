package com.devcity.retailos.tax.internal.web;

import com.devcity.retailos.tax.TaxRateInfo;
import com.devcity.retailos.tax.internal.service.TaxRateService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The shop's tax rates (TAXR-01's list, built early for the product editor, A-21): for someone who
 * edits the catalog or prices, or the shop's settings.
 */
@RestController
class TaxRatesController {

  private final TaxRateService rates;

  TaxRatesController(TaxRateService rates) {
    this.rates = rates;
  }

  @GetMapping(path = "/api/v1/tax-rates", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(
      "hasPermission('any', 'catalog.edit') or hasPermission('any', 'price.edit')"
          + " or hasPermission('any', 'tenant.settings')")
  public List<TaxRateView> listTaxRates() {
    return rates.rates().stream().map(TaxRateView::of).toList();
  }

  /**
   * One tax rate.
   *
   * @param rate a percentage as a decimal string, e.g. "18.0000"
   * @param validTo empty while current
   */
  record TaxRateView(
      UUID id, String name, BigDecimal rate, LocalDate validFrom, LocalDate validTo) {

    static TaxRateView of(TaxRateInfo info) {
      return new TaxRateView(info.id(), info.name(), info.rate(), info.validFrom(), info.validTo());
    }
  }
}
