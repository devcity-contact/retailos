package com.devcity.retailos.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationState;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * DB-01: Flyway migrates an empty PostgreSQL 18 when the application starts, every script applies,
 * the platform tables have the shapes Spring Modulith and ShedLock expect, and clean is refused
 * outside the local profile.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Testcontainers
class MigrationsIT {

  @Container @ServiceConnection
  static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

  @Autowired Flyway flyway;

  @Autowired JdbcClient jdbc;

  @Test
  void everyMigrationIsAppliedAndNoneIsPending() {
    MigrationInfo[] all = flyway.info().all();

    assertThat(all).isNotEmpty();
    assertThat(all)
        .allSatisfy(info -> assertThat(info.getState()).isEqualTo(MigrationState.SUCCESS));
    assertThat(flyway.info().pending()).isEmpty();
    assertThat(all[0].getVersion().getVersion()).isEqualTo("0.1");
  }

  @Test
  void theAppliedScriptsStillMatchTheirChecksums() {
    assertThat(flyway.validateWithResult().validationSuccessful).isTrue();
  }

  @Test
  void createsTheOutboxTableSpringModulithExpects() {
    assertThat(columns("event_publication"))
        .containsExactly(
            "id",
            "listener_id",
            "event_type",
            "serialized_event",
            "publication_date",
            "completion_date",
            "status",
            "completion_attempts",
            "last_resubmission_date");
  }

  @Test
  void createsTheLockTableShedLockExpects() {
    assertThat(columns("shedlock")).containsExactly("name", "lock_until", "locked_at", "locked_by");
  }

  @Test
  void refusesToCleanOutsideTheLocalProfile() {
    assertThatThrownBy(flyway::clean)
        .isInstanceOf(FlywayException.class)
        .hasMessageContaining("cleanDisabled");
    assertThat(columns("event_publication")).isNotEmpty();
  }

  List<String> columns(String table) {
    return jdbc.sql(
            "select column_name from information_schema.columns where table_name = :table"
                + " order by ordinal_position")
        .param("table", table)
        .query(String.class)
        .list();
  }
}
