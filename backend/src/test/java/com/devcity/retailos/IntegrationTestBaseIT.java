package com.devcity.retailos;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * TEST-01: the base every database test extends does what it promises: PostgreSQL 18; {@code asApp}
 * runs as {@code retailos_app} with the shop set (or none) and rolls back.
 */
class IntegrationTestBaseIT extends IntegrationTest {

  @Test
  void theDatabaseIsPostgres18() {
    assertThat(jdbc.sql("show server_version").query(String.class).single()).startsWith("18");
  }

  @Test
  void asAppRunsAsTheApplicationsRoleForTheShop() {
    UUID shop = newShop("City Pharmacy & Mart");

    Map<String, Object> seen =
        asApp(
            shop,
            db ->
                db.sql(
                        "select current_user as role,"
                            + " current_setting('app.tenant_id', true) as tenant")
                    .query()
                    .singleRow());

    assertThat(seen).containsEntry("role", "retailos_app").containsEntry("tenant", shop.toString());
  }

  @Test
  void asAppWithoutAShopSeesNoShop() {
    newShop("Hill Grocers");

    Integer visible =
        asApp(null, db -> db.sql("select count(*) from tenant").query(Integer.class).single());

    assertThat(visible).isZero();
  }

  @Test
  void asAppRollsBack() {
    UUID shop = newShop("City Pharmacy & Mart");
    asApp(
        shop,
        db ->
            db.sql("insert into branch (tenant_id, code, name) values (:t, 'CMB01', 'Colombo')")
                .param("t", shop)
                .update());

    assertThat(
            jdbc.sql("select count(*) from branch where tenant_id = :t")
                .param("t", shop)
                .query(Integer.class)
                .single())
        .isZero();
  }
}
