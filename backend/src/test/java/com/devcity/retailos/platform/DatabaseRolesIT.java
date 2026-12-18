package com.devcity.retailos.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devcity.retailos.IntegrationTest;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * DB-02: the database roles after the migrations. The application's role reads and writes rows but
 * never changes the schema, owns nothing and can't bypass row-level security (INV-01); the
 * reporting role only reads, and not the platform tables; tables created later get the same grants;
 * and the append-only tables refuse UPDATE and DELETE to the application (INV-02, INV-04, INV-09).
 *
 * <p>Each check runs as the role with {@code SET LOCAL ROLE} in a transaction that is rolled back.
 */
class DatabaseRolesIT extends IntegrationTest {

  static final String APP = "retailos_app";
  static final String REPORTING = "retailos_reporting";

  /** Facts: rows that are never changed or removed once written (data-model.html#conventions). */
  static final List<String> APPEND_ONLY =
      List.of(
          "audit_log",
          "stock_movement",
          "sale",
          "sale_line",
          "sale_line_allocation",
          "payment",
          "receipt_registry",
          "sale_return",
          "sale_return_line",
          "refund_payment",
          "credit_ledger");

  @ParameterizedTest(name = "{0}")
  @ValueSource(strings = {APP, REPORTING})
  void rolesCannotLogInBypassRowSecurityOrAdministerAnything(String role) {
    Map<String, Object> attributes =
        jdbc.sql(
                "select rolcanlogin, rolbypassrls, rolsuper, rolcreaterole, rolcreatedb"
                    + " from pg_roles where rolname = :role")
            .param("role", role)
            .query()
            .singleRow();

    assertThat(attributes)
        .containsEntry("rolcanlogin", false)
        .containsEntry("rolbypassrls", false)
        .containsEntry("rolsuper", false)
        .containsEntry("rolcreaterole", false)
        .containsEntry("rolcreatedb", false);
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(strings = {APP, REPORTING})
  void rolesOwnNothingAndCannotCreateInTheSchema(String role) {
    Integer owned =
        jdbc.sql(
                "select count(*) from pg_class c join pg_roles r on r.oid = c.relowner"
                    + " where r.rolname = :role")
            .param("role", role)
            .query(Integer.class)
            .single();
    Boolean canCreate =
        jdbc.sql("select has_schema_privilege(:role, 'public', 'CREATE')")
            .param("role", role)
            .query(Boolean.class)
            .single();

    assertThat(owned).isZero();
    assertThat(canCreate).isFalse();
  }

  @Test
  void theApplicationReadsAndWritesThePlatformTables() {
    Integer rows =
        as(
            APP,
            db -> {
              db.sql("insert into shedlock values ('db-02', now(), now(), 'test')").update();
              db.sql("update shedlock set locked_by = 'test-2' where name = 'db-02'").update();
              // Only this test's row: a scheduled job may take its own lock meanwhile.
              int count =
                  db.sql("select count(*) from shedlock where name = 'db-02'")
                      .query(Integer.class)
                      .single();
              db.sql("delete from shedlock where name = 'db-02'").update();
              db.sql("select count(*) from event_publication").query(Integer.class).single();
              return count;
            });

    assertThat(rows).isEqualTo(1);
  }

  @Test
  void theApplicationCannotChangeTheSchema() {
    assertThatThrownBy(() -> as(APP, db -> db.sql("create table sneaky (id int)").update()))
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("permission denied for schema public");
    assertThatThrownBy(
            () -> as(APP, db -> db.sql("alter table shedlock add column note text").update()))
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("must be owner of table shedlock");
    assertThatThrownBy(() -> as(APP, db -> db.sql("truncate shedlock").update()))
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("permission denied for table shedlock");
  }

  @Test
  void reportingOnlyReadsAndNeverThePlatformTables() {
    assertThatThrownBy(
            () -> as(REPORTING, db -> db.sql("select * from event_publication").update()))
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("permission denied for table event_publication");
    assertThatThrownBy(() ->
            as(
                REPORTING,
                db -> db.sql("insert into shedlock values ('x', now(), now(), 'x')").update()))
        .isInstanceOf(DataAccessException.class)
        .rootCause()
        .hasMessageContaining("permission denied for table shedlock");
  }

  @Test
  void aTableCreatedLaterGetsTheGrantsByDefault() {
    TransactionTemplate rollback = new TransactionTemplate(transactionManager);
    Map<String, Object> privileges =
        rollback.execute(status -> {
          status.setRollbackOnly();
          jdbc.sql("create table later_table (id uuid primary key)").update();
          return jdbc.sql(
                  "select has_table_privilege('retailos_app', 'later_table', 'SELECT') as"
                      + " app_select, has_table_privilege('retailos_app', 'later_table', 'UPDATE')"
                      + " as app_update, has_table_privilege('retailos_app', 'later_table',"
                      + " 'TRUNCATE') as app_truncate, has_table_privilege('retailos_reporting',"
                      + " 'later_table', 'SELECT') as reporting_select,"
                      + " has_table_privilege('retailos_reporting', 'later_table', 'INSERT') as"
                      + " reporting_insert")
              .query()
              .singleRow();
        });

    assertThat(privileges)
        .containsEntry("app_select", true)
        .containsEntry("app_update", true)
        .containsEntry("app_truncate", false)
        .containsEntry("reporting_select", true)
        .containsEntry("reporting_insert", false);
  }

  @Test
  void appendOnlyTablesRefuseUpdateAndDeleteToTheApplication() {
    // DB-09: every fact table exists (V1, V3, V4), so a missing one fails rather than being
    // skipped.
    List<String> existing =
        jdbc.sql("select table_name from information_schema.tables where table_name in (:names)")
            .param("names", APPEND_ONLY)
            .query(String.class)
            .list();
    assertThat(existing).containsExactlyInAnyOrderElementsOf(APPEND_ONLY);

    for (String table : existing) {
      for (String privilege : List.of("UPDATE", "DELETE", "TRUNCATE")) {
        assertThat(
                jdbc.sql("select has_table_privilege(:role, :table, :privilege)")
                    .param("role", APP)
                    .param("table", table)
                    .param("privilege", privilege)
                    .query(Boolean.class)
                    .single())
            .as("%s may %s %s (INV-02, INV-04, INV-09)", APP, privilege, table)
            .isFalse();
      }
    }
  }

  static List<String> appendOnly() {
    return APPEND_ONLY;
  }

  /**
   * TEST-05: not only the rights, the statements themselves. As the application, an UPDATE and a
   * DELETE of any fact is refused before it touches a row (INV-02, INV-04, INV-09).
   */
  @ParameterizedTest(name = "{0}")
  @MethodSource("appendOnly")
  void theApplicationCannotUpdateOrDeleteAFact(String table) {
    assertThatThrownBy(
            () -> as(APP, db -> db.sql("update " + table + " set tenant_id = tenant_id").update()))
        .rootCause()
        .hasMessageContaining("permission denied for table " + table);
    assertThatThrownBy(() -> as(APP, db -> db.sql("delete from " + table).update()))
        .rootCause()
        .hasMessageContaining("permission denied for table " + table);
  }

  /** Runs the work as the role, in a transaction that is rolled back afterwards. */
  <T> T as(String role, Function<JdbcClient, T> work) {
    TransactionTemplate transaction = new TransactionTemplate(transactionManager);
    return transaction.execute(status -> {
      status.setRollbackOnly();
      jdbc.sql("set local role " + role).update();
      return work.apply(jdbc);
    });
  }
}
