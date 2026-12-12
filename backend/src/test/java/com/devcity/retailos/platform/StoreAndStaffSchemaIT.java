package com.devcity.retailos.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * DB-04: the store-and-staff tables of V1__store_and_staff.sql. All 20 exist; as the application's
 * role a shop sees only its own rows, sees nothing when no tenant is set, and can't write another
 * shop's (INV-01); a row can't point into another shop's data even where row-level security doesn't
 * look (foreign keys); one shift per register is open (BR-08); and a person has a role in a branch,
 * or in every branch, once.
 *
 * <p>The rows are written as the owner, which bypasses row-level security, as the migrations do;
 * the checks run as retailos_app with {@code SET LOCAL ROLE}, in transactions that are rolled back.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Testcontainers
class StoreAndStaffSchemaIT {

  @Container @ServiceConnection
  static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

  static final List<String> TABLES =
      List.of(
          "tenant",
          "tenant_module",
          "branch",
          "register",
          "app_user",
          "role",
          "role_permission",
          "user_role",
          "refresh_token",
          "device",
          "device_enrollment",
          "device_heartbeat",
          "audit_log",
          "cash_session",
          "cash_movement",
          "cash_count",
          "sync_change_log",
          "sync_cursor",
          "sync_inbox",
          "catalog_snapshot");

  @Autowired JdbcClient jdbc;

  @Autowired PlatformTransactionManager transactionManager;

  UUID shopA;
  UUID shopB;
  UUID branchA;
  UUID branchB;

  @BeforeEach
  void twoShops() {
    shopA = insertTenant("City Pharmacy & Mart");
    shopB = insertTenant("Hill Grocers");
    branchA = insertBranch(shopA, "CMB01");
    branchB = insertBranch(shopB, "KDY01");
  }

  @Test
  void createsTheTwentyTablesOfStepOne() {
    List<String> existing =
        jdbc.sql(
                "select table_name from information_schema.tables"
                    + " where table_schema = 'public' and table_name in (:names)")
            .param("names", TABLES)
            .query(String.class)
            .list();

    assertThat(existing).containsExactlyInAnyOrderElementsOf(TABLES);
  }

  @Test
  void aShopSeesOnlyItsOwnRows() {
    List<UUID> branches =
        asApp(shopA, db -> db.sql("select id from branch").query(UUID.class).list());
    List<UUID> tenants =
        asApp(shopA, db -> db.sql("select id from tenant").query(UUID.class).list());

    assertThat(branches).containsExactly(branchA);
    assertThat(tenants).containsExactly(shopA);
  }

  @Test
  void withoutATenantNothingIsVisible() {
    Integer branches =
        asApp(null, db -> db.sql("select count(*) from branch").query(Integer.class).single());
    Integer tenants =
        asApp(null, db -> db.sql("select count(*) from tenant").query(Integer.class).single());

    assertThat(branches).isZero();
    assertThat(tenants).isZero();
  }

  /**
   * On a pooled connection where an earlier transaction set the tenant, the setting reads back as
   * an empty string, not null. It must mean "no tenant" (nothing visible), not an error.
   */
  @Test
  void aTenantResetToEmptySeesNothingWithoutAnError() {
    Integer branches =
        asApp(
            null,
            db -> {
              db.sql("select set_config('app.tenant_id', :t, false)")
                  .param("t", shopA.toString())
                  .query(String.class)
                  .single();
              db.sql("select set_config('app.tenant_id', '', false)").query(String.class).single();
              return db.sql("select count(*) from branch").query(Integer.class).single();
            });

    assertThat(branches).isZero();
  }

  @Test
  void aShopCannotWriteAnotherShopsRows() {
    assertThatThrownBy(() ->
            asApp(
                shopA,
                db ->
                    db.sql(
                            "insert into branch (tenant_id, code, name)"
                                + " values (:tenant, 'XX01', 'Not mine')")
                        .param("tenant", shopB)
                        .update()))
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("row-level security");
  }

  @Test
  void aRowCannotPointIntoAnotherShop() {
    // As the owner, so row-level security doesn't hide anything: the foreign key alone refuses it.
    assertThatThrownBy(() ->
            jdbc.sql(
                    "insert into register (tenant_id, branch_id, code)"
                        + " values (:tenant, :otherShopsBranch, 'R01')")
                .param("tenant", shopA)
                .param("otherShopsBranch", branchB)
                .update())
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("register_tenant_id_branch_id_fkey");
  }

  @Test
  void aRegisterHasOneOpenShift() {
    UUID register = insertRegister(shopA, branchA, "R01");
    UUID cashier = insertUser(shopA, "Nimal Perera");
    openShift(shopA, register, cashier);

    assertThatThrownBy(() -> openShift(shopA, register, cashier))
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("cash_session_one_open_per_register");
  }

  @Test
  void aPersonHasARoleInABranchOrEveryBranchOnce() {
    UUID manager = insertUser(shopA, "Kumari Silva");
    UUID role =
        jdbc.sql("insert into role (tenant_id, name) values (:t, 'Manager') returning id")
            .param("t", shopA)
            .query(UUID.class)
            .single();
    String grant =
        "insert into user_role (tenant_id, user_id, role_id, branch_id)"
            + " values (:t, :user, :role, null)";
    jdbc.sql(grant).param("t", shopA).param("user", manager).param("role", role).update();

    assertThatThrownBy(() ->
            jdbc.sql(grant).param("t", shopA).param("user", manager).param("role", role).update())
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("duplicate key");
  }

  @Test
  void theApplicationAddsToTheAuditLogButNeverChangesIt() {
    Integer added =
        asApp(
            shopA,
            db ->
                db.sql(
                        "insert into audit_log (tenant_id, occurred_at, action, entity, hash)"
                            + " values (:t, now(), 'branch.create', 'branch', '\\x00')")
                    .param("t", shopA)
                    .update());

    assertThat(added).isEqualTo(1);
    assertThatThrownBy(
            () -> asApp(shopA, db -> db.sql("update audit_log set action = 'x'").update()))
        .rootCause()
        .hasMessageContaining("permission denied for table audit_log");
    assertThatThrownBy(() -> asApp(shopA, db -> db.sql("delete from audit_log").update()))
        .rootCause()
        .hasMessageContaining("permission denied for table audit_log");
  }

  // ---- Helpers: rows written as the owner ------------------------------------------------------

  UUID insertTenant(String name) {
    return jdbc.sql("insert into tenant (name) values (:name) returning id")
        .param("name", name)
        .query(UUID.class)
        .single();
  }

  UUID insertBranch(UUID tenant, String code) {
    return jdbc.sql(
            "insert into branch (tenant_id, code, name) values (:t, :code, :code) returning id")
        .param("t", tenant)
        .param("code", code)
        .query(UUID.class)
        .single();
  }

  UUID insertRegister(UUID tenant, UUID branch, String code) {
    return jdbc.sql(
            "insert into register (tenant_id, branch_id, code) values (:t, :b, :code) returning id")
        .param("t", tenant)
        .param("b", branch)
        .param("code", code)
        .query(UUID.class)
        .single();
  }

  UUID insertUser(UUID tenant, String name) {
    return jdbc.sql("insert into app_user (tenant_id, full_name) values (:t, :name) returning id")
        .param("t", tenant)
        .param("name", name)
        .query(UUID.class)
        .single();
  }

  void openShift(UUID tenant, UUID register, UUID cashier) {
    jdbc.sql(
            "insert into cash_session (tenant_id, register_id, opened_by, opened_at,"
                + " business_date, opening_float) values (:t, :r, :c, :at, :day, 5000)")
        .param("t", tenant)
        .param("r", register)
        .param("c", cashier)
        .param("at", OffsetDateTime.now(ZoneOffset.UTC))
        .param("day", LocalDate.of(2026, 12, 12))
        .update();
  }

  /**
   * Runs the work as retailos_app with the tenant set as each transaction will (TNT-02), or none,
   * in a transaction that is rolled back.
   */
  <T> T asApp(UUID tenant, Function<JdbcClient, T> work) {
    return new TransactionTemplate(transactionManager)
        .execute(status -> {
          status.setRollbackOnly();
          jdbc.sql("set local role retailos_app").update();
          if (tenant != null) {
            jdbc.sql("select set_config('app.tenant_id', :t, true)")
                .param("t", tenant.toString())
                .query(String.class)
                .single();
          }
          return work.apply(jdbc);
        });
  }
}
