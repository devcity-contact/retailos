package com.devcity.retailos.testdata;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * One shop in a test, with what a shop always has: a branch ({@code CMB01}), a register ({@code
 * R01}) and a stock location ({@code Shop floor}). Everything else is made when a test asks for it,
 * so a test reads like the business (TEST-02):
 *
 * <pre>{@code
 * TestShop pharmacy = aShop("City Pharmacy & Mart");
 * TestProduct panadol = pharmacy.product("Panadol 500mg").batchTracked().create();
 * UUID batch = pharmacy.batch(panadol).lot("B-1001").expires(LocalDate.of(2027, 6, 30)).create();
 * UUID sale = pharmacy.sale().on(today).create();
 * }</pre>
 *
 * <p>The shared defaults (a category, VAT standard 18%, the unit Strip, the RETAIL price list, a
 * cashier, the shift sales go on, and cash) are made the first time something needs them, then
 * reused. The rows are written through the test's {@code JdbcClient} in whatever transaction and
 * role it is in: usually the owner, which bypasses row-level security. A builder makes what it
 * needs when it is made, so build outside {@code asApp} and {@code create()} inside it to write the
 * row itself as the application.
 */
public final class TestShop {

  private final JdbcClient jdbc;
  private final String branchCode;
  private final UUID tenant;
  private final UUID branch;
  private final UUID register;
  private final UUID location;
  private final AtomicInteger counter = new AtomicInteger();

  private UUID category;
  private UUID taxRate;
  private UUID unit;
  private UUID priceList;
  private UUID cashier;
  private UUID shift;
  private UUID cash;

  /** Makes the shop through the given client; see {@code IntegrationTest#aShop}. */
  public static TestShop create(JdbcClient jdbc, String name, String branchCode) {
    return new TestShop(jdbc, name, branchCode);
  }

  private TestShop(JdbcClient jdbc, String name, String branchCode) {
    this.jdbc = jdbc;
    this.branchCode = branchCode;
    this.tenant = insert("insert into tenant (name) values (:name)", Map.of("name", name));
    this.branch =
        insert(
            "insert into branch (tenant_id, code, name) values (:t, :code, :code)",
            Map.of("t", tenant, "code", branchCode));
    this.register =
        insert(
            "insert into register (tenant_id, branch_id, code) values (:t, :b, 'R01')",
            Map.of("t", tenant, "b", branch));
    this.location =
        insert(
            "insert into stock_location (tenant_id, branch_id, name) values (:t, :b, 'Shop floor')",
            Map.of("t", tenant, "b", branch));
  }

  // ---- What every shop has --------------------------------------------------------------------

  public UUID tenant() {
    return tenant;
  }

  public UUID branch() {
    return branch;
  }

  /** The branch's code, the first part of every receipt number. */
  public String branchCode() {
    return branchCode;
  }

  public UUID register() {
    return register;
  }

  public UUID location() {
    return location;
  }

  // ---- Shared defaults, made on first use -----------------------------------------------------

  /** The category Medicine. */
  public UUID category() {
    if (category == null) {
      category = insert("insert into category (tenant_id, name) values (:t, 'Medicine')", shop());
    }
    return category;
  }

  /** VAT standard, 18% from 1 January 2024. */
  public UUID taxRate() {
    if (taxRate == null) {
      taxRate =
          insert(
              "insert into tax_rate (tenant_id, name, rate, valid_from)"
                  + " values (:t, 'VAT standard', 18, date '2024-01-01')",
              shop());
    }
    return taxRate;
  }

  /** The unit Strip, counted without decimals. */
  public UUID unit() {
    if (unit == null) {
      unit =
          insert("insert into unit (tenant_id, name, symbol) values (:t, 'Strip', 'str')", shop());
    }
    return unit;
  }

  /** The RETAIL price list. */
  public UUID priceList() {
    if (priceList == null) {
      priceList = insert("insert into price_list (tenant_id, name) values (:t, 'RETAIL')", shop());
    }
    return priceList;
  }

  /** Kumari Silva, who works the register. */
  public UUID cashier() {
    if (cashier == null) {
      cashier = user("Kumari Silva");
    }
    return cashier;
  }

  /** The cashier's open shift on the register, which sales go on. */
  public UUID shift() {
    if (shift == null) {
      shift = openShift(cashier());
    }
    return shift;
  }

  /** The tender CASH. */
  public UUID cash() {
    if (cash == null) {
      cash =
          insert(
              "insert into tender_type (tenant_id, code, name) values (:t, 'CASH', 'Cash')",
              shop());
    }
    return cash;
  }

  // ---- Things a test asks for ------------------------------------------------------------------

  /** A person who works at the shop. */
  public UUID user(String fullName) {
    return insert(
        "insert into app_user (tenant_id, full_name) values (:t, :name)",
        Map.of("t", tenant, "name", fullName));
  }

  /** Another branch of the shop, e.g. {@code KDY01}. */
  public UUID branch(String code) {
    return insert(
        "insert into branch (tenant_id, code, name) values (:t, :code, :code)",
        Map.of("t", tenant, "code", code));
  }

  /** A role of the shop with exactly these permissions. */
  public UUID role(String name, String... permissions) {
    UUID role =
        insert(
            "insert into role (tenant_id, name) values (:t, :name)",
            Map.of("t", tenant, "name", name));
    for (String permission : permissions) {
      jdbc.sql("insert into role_permission (tenant_id, role_id, permission) values (:t, :r, :p)")
          .params(Map.of("t", tenant, "r", role, "p", permission))
          .update();
    }
    return role;
  }

  /** Gives the person the role in one branch, or in every branch when {@code branch} is null. */
  public void grant(UUID user, UUID role, UUID branch) {
    jdbc.sql(
            "insert into user_role (tenant_id, user_id, role_id, branch_id)"
                + " values (:t, :u, :r, :b)")
        .param("t", tenant)
        .param("u", user)
        .param("r", role)
        .param("b", branch)
        .update();
  }

  /** A business the shop buys from. */
  public UUID supplier(String name) {
    return insert(
        "insert into supplier (tenant_id, name) values (:t, :name)",
        Map.of("t", tenant, "name", name));
  }

  /** Opens a shift on the register for the person, today, with a float of Rs 5,000. */
  public UUID openShift(UUID openedBy) {
    return insert(
        "insert into cash_session (tenant_id, register_id, opened_by, opened_at, business_date,"
            + " opening_float) values (:t, :r, :by, now(), current_date, 5000)",
        Map.of("t", tenant, "r", register, "by", openedBy));
  }

  /** A product with one SKU, in the default category, unit and tax rate unless told otherwise. */
  public ProductBuilder product(String name) {
    return new ProductBuilder(this, name);
  }

  /** A batch of the product at the shop's location. */
  public BatchBuilder batch(TestProduct product) {
    return new BatchBuilder(this, product);
  }

  /**
   * A completed sale of Rs 118 (Rs 18 VAT) on the register's open shift, today unless told
   * otherwise, with the next receipt number.
   */
  public SaleBuilder sale() {
    return new SaleBuilder(this);
  }

  // ---- For the builders ------------------------------------------------------------------------

  JdbcClient jdbc() {
    return jdbc;
  }

  int next() {
    return counter.incrementAndGet();
  }

  Map<String, Object> shop() {
    return Map.of("t", tenant);
  }

  UUID insert(String sql, Map<String, Object> params) {
    return jdbc.sql(sql + " returning id").params(params).query(UUID.class).single();
  }

  /** The business date of a shift opened today. */
  LocalDate today() {
    return jdbc.sql("select current_date").query(LocalDate.class).single();
  }
}
