package com.devcity.retailos.platform.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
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
 * DB-10: the large fact tables are partitioned by month, each with a default partition, and the
 * nightly job keeps the months ahead. The application may run the job's function but can't create
 * anything else with it, and gets no rights on a partition it creates (INV-01). A month whose rows
 * already sit in the default partition is left alone and reported, not broken.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Testcontainers
class PartitionsIT {

  @Container @ServiceConnection
  static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

  static final List<String> MONTHLY =
      List.of("sale", "sale_line", "payment", "stock_movement", "audit_log");

  @Autowired JdbcClient jdbc;

  @Autowired PlatformTransactionManager transactionManager;

  @Autowired PartitionMaintenanceJob job;

  LocalDate thisMonth;

  @BeforeEach
  void month() {
    thisMonth =
        jdbc.sql("select date_trunc('month', current_date)::date").query(LocalDate.class).single();
  }

  @Test
  void theLargeFactTablesArePartitionedByMonthWithADefault() {
    for (String table : MONTHLY) {
      assertThat(
              jdbc.sql("select relkind::text from pg_class where relname = :t")
                  .param("t", table)
                  .query(String.class)
                  .single())
          .as(table)
          .isEqualTo("p");
      assertThat(exists(table + "_default")).as(table + "_default").isTrue();
      assertThat(exists(partition(table, thisMonth))).as(partition(table, thisMonth)).isTrue();
    }
  }

  @Test
  void theJobKeepsEveryTableThreeMonthsAheadAndIsSafeToRunAgain() {
    List<PartitionMaintenanceJob.Outcome> first = job.ensureAhead();
    List<PartitionMaintenanceJob.Outcome> second = job.ensureAhead();

    // Five tables, this month and three ahead.
    assertThat(first).hasSize(20);
    for (String table : MONTHLY) {
      assertThat(exists(partition(table, thisMonth.plusMonths(3)))).as(table).isTrue();
    }
    assertThat(second).extracting(PartitionMaintenanceJob.Outcome::result).containsOnly("exists");
  }

  @Test
  void theApplicationCanRunTheFunctionButGetsNoRightsOnWhatItCreates() {
    String created = partition("audit_log", thisMonth.plusMonths(9));

    // All in the application's rolled-back transaction, where the new partition exists.
    List<Object> seen =
        asApp(db ->
            List.of(
                db.sql("select result from ensure_partitions_ahead(9)").query(String.class).list(),
                db.sql("select to_regclass(:t) is not null")
                    .param("t", created)
                    .query(Boolean.class)
                    .single(),
                db.sql("select has_table_privilege('retailos_app', :t, 'SELECT')")
                    .param("t", created)
                    .query(Boolean.class)
                    .single()));

    assertThat(seen.get(0)).asInstanceOf(InstanceOfAssertFactories.LIST).contains("created");
    assertThat(seen.get(1)).isEqualTo(true);
    assertThat(seen.get(2)).isEqualTo(false);
  }

  @Test
  void theApplicationCannotCallTheSingleMonthFunctionOrCreateOtherTables() {
    assertThatThrownBy(() ->
            asApp(db ->
                db.sql("select ensure_month_partition('sale', current_date)")
                    .query(String.class)
                    .single()))
        .rootCause()
        .hasMessageContaining("permission denied for function ensure_month_partition");
    assertThatThrownBy(() ->
            jdbc.sql("select ensure_month_partition('tenant', current_date)")
                .query(String.class)
                .single())
        .rootCause()
        .hasMessageContaining("tenant is not partitioned by month");
  }

  @Test
  void aMonthWithRowsInTheDefaultPartitionIsLeftAloneAndReported() {
    LocalDate farAway = LocalDate.of(2041, 5, 1);
    UUID tenant =
        jdbc.sql("insert into tenant (name) values ('City Pharmacy & Mart') returning id")
            .query(UUID.class)
            .single();
    jdbc.sql(
            "insert into audit_log (tenant_id, occurred_at, action, entity, hash, created_at)"
                + " values (:t, now(), 'clock.skew', 'test', '\\x00', timestamptz '2041-05-10"
                + " 08:00Z')")
        .param("t", tenant)
        .update();

    String result =
        jdbc.sql("select ensure_month_partition('audit_log', :day)")
            .param("day", farAway)
            .query(String.class)
            .single();

    assertThat(result).isEqualTo("blocked");
    assertThat(exists(partition("audit_log", farAway))).isFalse();
    assertThat(
            jdbc.sql("select tableoid::regclass::text from audit_log where action = 'clock.skew'")
                .query(String.class)
                .single())
        .isEqualTo("audit_log_default");
  }

  @Test
  void aStockExceptionPointsToAMovementWithItsTime() {
    assertThat(
            jdbc.sql(
                    "select count(*) from pg_constraint where conname ="
                        + " 'stock_exception_movement_fkey'")
                .query(Integer.class)
                .single())
        .isEqualTo(1);
  }

  // ---- Helpers ---------------------------------------------------------------------------------

  static String partition(String table, LocalDate month) {
    return "%s_y%dm%02d".formatted(table, month.getYear(), month.getMonthValue());
  }

  boolean exists(String table) {
    return Boolean.TRUE.equals(
        jdbc.sql("select to_regclass(:t) is not null")
            .param("t", table)
            .query(Boolean.class)
            .single());
  }

  /** Runs the work as retailos_app, in a transaction that is rolled back. */
  <T> T asApp(Function<JdbcClient, T> work) {
    return new TransactionTemplate(transactionManager)
        .execute(status -> {
          status.setRollbackOnly();
          jdbc.sql("set local role retailos_app").update();
          return work.apply(jdbc);
        });
  }
}
