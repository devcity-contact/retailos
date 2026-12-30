package com.devcity.retailos.tax.internal.repository;

import com.devcity.retailos.tax.TaxRateInfo;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The shop's tax rates (dd:tax_rate). Row-level security shows only the shop the transaction is set
 * to (INV-01). Adding and changing them comes with TAXR-01.
 */
@Repository
public class TaxRateRepository {

  private static final String COLUMNS = "select id, name, rate, valid_from, valid_to from tax_rate";

  private final JdbcClient jdbc;

  public TaxRateRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public List<TaxRateInfo> all() {
    return jdbc.sql(COLUMNS + " order by name, valid_from desc").query(TaxRateInfo.class).list();
  }

  public Optional<TaxRateInfo> find(UUID id) {
    return jdbc.sql(COLUMNS + " where id = :id")
        .param("id", id)
        .query(TaxRateInfo.class)
        .optional();
  }
}
