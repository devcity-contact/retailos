package com.devcity.retailos.platform.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devcity.retailos.TestApplications;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * DEPL-03: migrations as their own step. The migration step (profile {@code migrate}) applies the
 * migrations as the owner, gives {@code retailos_app} its login and ends; the application then
 * connects as {@code retailos_app}, only validates, and refuses a database the step hasn't
 * migrated. The step sets the login of no other role, and running it again rotates the password.
 */
@Testcontainers
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class MigrationStepIT {

  @Container static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

  static final String APP_PASSWORD = "app-password-from-the-secret-store";

  @TestConfiguration(proxyBeanMethods = false)
  static class Probe {}

  static ConfigurableApplicationContext migrationStep(String appUser, String appPassword) {
    return TestApplications.start(
        postgres,
        Probe.class,
        "spring.profiles.active=test,migrate",
        "DB_USER=" + appUser,
        "DB_PASSWORD=" + appPassword);
  }

  static ConfigurableApplicationContext application(String url, String user, String password) {
    return TestApplications.start(
        postgres,
        Probe.class,
        "retailos.database.migrations=validate",
        "spring.datasource.url=" + url,
        "spring.datasource.username=" + user,
        "spring.datasource.password=" + password);
  }

  @Test
  @Order(1)
  void theStepMigratesAndGivesTheApplicationItsLogin() throws SQLException {
    try (ConfigurableApplicationContext step = migrationStep("retailos_app", APP_PASSWORD)) {
      JdbcClient owner = step.getBean(JdbcClient.class);
      assertThat(
              owner
                  .sql("select count(*) from flyway_schema_history where success")
                  .query(Integer.class)
                  .single())
          .isGreaterThanOrEqualTo(3);
      assertThat(step.getEnvironment().getProperty("spring.main.web-application-type"))
          .isEqualTo("none");
    }

    assertThat(currentUser("retailos_app", APP_PASSWORD)).isEqualTo("retailos_app");
  }

  @Test
  @Order(2)
  void theApplicationConnectsAsRetailosAppAndOnlyValidates() {
    try (ConfigurableApplicationContext app =
        application(postgres.getJdbcUrl(), "retailos_app", APP_PASSWORD)) {
      JdbcClient jdbc = app.getBean(JdbcClient.class);

      assertThat(jdbc.sql("select current_user").query(String.class).single())
          .isEqualTo("retailos_app");
      assertThatThrownBy(() -> jdbc.sql("create table sneaky (id int)").update())
          .rootCause()
          .hasMessageContaining("permission denied for schema public");
    }
  }

  @Test
  @Order(3)
  void theApplicationRefusesADatabaseTheStepHasNotMigrated() throws SQLException {
    try (Connection owner = ownerConnection();
        Statement statement = owner.createStatement()) {
      statement.execute("create database not_migrated");
    }
    String url = postgres.getJdbcUrl().replace("/" + postgres.getDatabaseName(), "/not_migrated");

    assertThatThrownBy(() -> application(url, postgres.getUsername(), postgres.getPassword()))
        .rootCause()
        .hasMessageContaining("Validate failed");
    assertThatThrownBy(() -> application(url, postgres.getUsername(), postgres.getPassword()))
        .hasStackTraceContaining("Run the migration step first");
  }

  @Test
  @Order(4)
  void theStepSetsTheLoginOfNoOtherRole() {
    assertThatThrownBy(() -> migrationStep(postgres.getUsername(), "anything"))
        .hasStackTraceContaining("only sets the login of retailos_app");
  }

  @Test
  @Order(5)
  void runningTheStepAgainRotatesThePassword() throws SQLException {
    String rotated = "a-new-password-after-rotation";

    migrationStep("retailos_app", rotated).close();

    assertThat(currentUser("retailos_app", rotated)).isEqualTo("retailos_app");
    assertThatThrownBy(() -> currentUser("retailos_app", APP_PASSWORD))
        .hasMessageContaining("password authentication failed");
  }

  static String currentUser(String user, String password) throws SQLException {
    try (Connection connection =
            DriverManager.getConnection(postgres.getJdbcUrl(), user, password);
        Statement statement = connection.createStatement();
        ResultSet result = statement.executeQuery("select current_user")) {
      result.next();
      return result.getString(1);
    }
  }

  static Connection ownerConnection() throws SQLException {
    return DriverManager.getConnection(
        postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
  }
}
