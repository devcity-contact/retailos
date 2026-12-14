package com.devcity.retailos.tenancy.internal.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The current shop's row in {@code tenant} and its {@code tenant_module} rows. Row-level security
 * shows a transaction only the shop it is set to (TNT-02), so these queries name no shop: without
 * one they find nothing.
 */
@Repository
public class TenantRepository {

  private final JdbcClient jdbc;

  public TenantRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** The current shop's status, as stored; empty without a shop. */
  public Optional<String> status() {
    return jdbc.sql("select status from tenant").query(String.class).optional();
  }

  /** The keys of the current shop's switched-on modules, in order. */
  public List<String> enabledModules() {
    return jdbc.sql("select module_key from tenant_module where enabled order by module_key")
        .query(String.class)
        .list();
  }
}
