package com.devcity.retailos.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * DB-11: a shop's starting reference data, from V6__reference_data.sql. As the application, with
 * the shop's tenant set, {@code seed_tenant_reference_data} gives it the six built-in roles with
 * the permissions of security.html#rbac, payment types, common units and Sri Lanka VAT; it is safe
 * to run again; and it refuses to seed any shop but the one the transaction is set to (INV-01).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Testcontainers
class ReferenceDataIT {

  @Container @ServiceConnection
  static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

  @Autowired JdbcClient jdbc;

  @Autowired PlatformTransactionManager transactionManager;

  UUID shop;

  @BeforeEach
  void aNewShop() {
    shop =
        jdbc.sql("insert into tenant (name) values ('City Pharmacy & Mart') returning id")
            .query(UUID.class)
            .single();
  }

  @Test
  void aShopStartsWithTheSixBuiltInRolesAndTheirPermissions() {
    Map<String, List<String>> roles =
        asApp(
            shop,
            db -> {
              seed(db);
              return permissionsByRole(db);
            });

    List<String> all = jdbc.sql("select system_permissions()").query(String.class).list();
    assertThat(roles)
        .containsOnlyKeys(
            "Owner", "Manager", "Cashier", "Stock keeper", "Pharmacist", "Accountant");
    assertThat(roles.get("Owner")).containsExactlyInAnyOrderElementsOf(all);
    assertThat(roles.get("Cashier"))
        .containsExactlyInAnyOrder(
            "sale.create",
            "sale.discount.within_limit",
            "sale.void_open",
            "refund.create.within_limit",
            "shift.open_close",
            "customer.edit");
    assertThat(roles.get("Manager")).doesNotContain("tenant.settings", "tenant.modules");
    assertThat(roles.get("Accountant")).doesNotContain("sale.create");
  }

  @Test
  void everyGrantedPermissionIsASystemPermission() {
    List<String> stray =
        asApp(
            shop,
            db -> {
              seed(db);
              return db.sql(
                      "select distinct permission from role_permission"
                          + " where permission not in (select system_permissions())")
                  .query(String.class)
                  .list();
            });

    assertThat(stray).isEmpty();
  }

  @Test
  void aShopStartsWithPaymentTypesUnitsAndSriLankaVat() {
    List<Object> seen =
        asApp(
            shop,
            db -> {
              seed(db);
              return List.of(
                  db.sql("select code from tender_type").query(String.class).list(),
                  db.sql("select name from unit").query(String.class).list(),
                  db.sql("select rate from tax_rate where name = 'VAT standard'")
                      .query(BigDecimal.class)
                      .single());
            });

    assertThat(seen.get(0))
        .asInstanceOf(InstanceOfAssertFactories.LIST)
        .containsExactlyInAnyOrder("CASH", "CARD", "LANKAQR", "CREDIT");
    assertThat(seen.get(1))
        .asInstanceOf(InstanceOfAssertFactories.LIST)
        .contains("Piece", "Strip", "Box", "Kilogram", "Litre");
    assertThat((BigDecimal) seen.get(2)).isEqualByComparingTo("18");
  }

  @Test
  void seedingAgainAddsNothingAndKeepsTheShopsChanges() {
    Integer rows =
        asApp(
            shop,
            db -> {
              seed(db);
              db.sql("update tender_type set name = 'Cash (LKR)' where code = 'CASH'").update();
              int before = count(db);
              seed(db);
              assertThat(
                      db.sql("select name from tender_type where code = 'CASH'")
                          .query(String.class)
                          .single())
                  .isEqualTo("Cash (LKR)");
              return count(db) - before;
            });

    assertThat(rows).isZero();
  }

  @Test
  void aShopCanOnlySeedItself() {
    UUID otherShop =
        jdbc.sql("insert into tenant (name) values ('Hill Grocers') returning id")
            .query(UUID.class)
            .single();

    assertThatThrownBy(() ->
            asApp(
                shop,
                db ->
                    db.sql("select seed_tenant_reference_data(:t)")
                        .param("t", otherShop)
                        .query()
                        .listOfRows()))
        .rootCause()
        .hasMessageContaining("set app.tenant_id to " + otherShop);
  }

  // ---- Helpers ---------------------------------------------------------------------------------

  void seed(JdbcClient db) {
    // Returns void: one row with nothing in it.
    db.sql("select seed_tenant_reference_data(:t)").param("t", shop).query().listOfRows();
  }

  static Map<String, List<String>> permissionsByRole(JdbcClient db) {
    return db
        .sql(
            "select r.name, p.permission from role r"
                + " join role_permission p on p.tenant_id = r.tenant_id and p.role_id = r.id"
                + " where r.builtin")
        .query((rs, row) -> Map.entry(rs.getString(1), rs.getString(2)))
        .list()
        .stream()
        .collect(
            Collectors.groupingBy(
                Map.Entry::getKey, Collectors.mapping(Map.Entry::getValue, Collectors.toList())));
  }

  static int count(JdbcClient db) {
    return db.sql(
            "select (select count(*) from role) + (select count(*) from role_permission)"
                + " + (select count(*) from tender_type) + (select count(*) from unit)"
                + " + (select count(*) from tax_rate)")
        .query(Integer.class)
        .single();
  }

  /** Runs the work as retailos_app with the tenant set, in a transaction that is rolled back. */
  <T> T asApp(UUID tenant, Function<JdbcClient, T> work) {
    return new TransactionTemplate(transactionManager)
        .execute(status -> {
          status.setRollbackOnly();
          jdbc.sql("set local role retailos_app").update();
          jdbc.sql("select set_config('app.tenant_id', :t, true)")
              .param("t", tenant.toString())
              .query(String.class)
              .single();
          return work.apply(jdbc);
        });
  }
}
