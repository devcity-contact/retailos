package com.devcity.retailos.tax.internal.service;

import com.devcity.retailos.tax.TaxApi;
import com.devcity.retailos.tax.TaxRateInfo;
import com.devcity.retailos.tax.internal.repository.TaxRateRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The shop's tax rates, for the product editor and other modules (TAXR-01, read side). */
@Service
@Transactional(readOnly = true)
public class TaxRateService implements TaxApi {

  private final TaxRateRepository rates;

  public TaxRateService(TaxRateRepository rates) {
    this.rates = rates;
  }

  @Override
  public List<TaxRateInfo> rates() {
    return rates.all();
  }

  @Override
  public Optional<TaxRateInfo> rate(UUID id) {
    return rates.find(id);
  }
}
