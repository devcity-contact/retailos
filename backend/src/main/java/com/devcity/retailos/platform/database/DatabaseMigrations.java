package com.devcity.retailos.platform.database;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import javax.sql.DataSource;
import org.flywaydb.core.api.exception.FlywayValidateException;
import org.postgresql.PGConnection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * Migrations as their own step (DEPL-03, ../Doc/deployment.html#migrations).
 *
 * <p>In staging and production the backend runs twice per deploy, from the same image. First with
 * the profile {@code migrate}: it connects as the owner, applies the migrations, gives the role
 * {@code retailos_app} its login with the password from {@code DB_PASSWORD}, and exits. Then as the
 * application: it connects as {@code retailos_app}, which can't change the schema (DB-02), and only
 * checks that every migration of its release is applied and none changed; if not, it doesn't start.
 * On your computer and in the tests the application migrates on start, as the owner.
 */
@Configuration(proxyBeanMethods = false)
public class DatabaseMigrations {

  /** The only role whose login the migration step sets (DB-02). */
  static final String APP_ROLE = "retailos_app";

  private static final Logger log = LoggerFactory.getLogger(DatabaseMigrations.class);

  @Bean
  public FlywayMigrationStrategy flywayMigrationStrategy(DatabaseProperties properties) {
    return switch (properties.migrations()) {
      case APPLY, APPLY_AND_EXIT -> flyway -> flyway.migrate();
      case VALIDATE ->
          flyway -> {
            try {
              flyway.validate();
            } catch (FlywayValidateException e) {
              throw new IllegalStateException(
                  "The database doesn't match this release's migrations. Run the migration step"
                      + " first (SPRING_PROFILES_ACTIVE=<environment>,migrate), then start the"
                      + " application. Flyway says: "
                      + e.getMessage(),
                  e);
            }
          };
    };
  }

  /**
   * The migration step's last part: {@code retailos_app} may log in, with the password the
   * application will use. The password is hashed here (SCRAM-SHA-256) before it is sent, so the
   * database never sees or logs it. Running it again sets the same or a rotated password.
   */
  @Bean
  @ConditionalOnProperty(name = "retailos.database.migrations", havingValue = "apply-and-exit")
  public ApplicationRunner appRoleLogin(DataSource dataSource, Environment environment) {
    return arguments -> {
      String role = environment.getRequiredProperty("retailos.database.app-user");
      String password = environment.getRequiredProperty("retailos.database.app-password");
      if (!APP_ROLE.equals(role)) {
        throw new IllegalStateException(
            "The migration step only sets the login of "
                + APP_ROLE
                + ", and DB_USER is "
                + role
                + ": the application must connect as "
                + APP_ROLE
                + " (DB-02).");
      }
      try (Connection connection = dataSource.getConnection()) {
        connection
            .unwrap(PGConnection.class)
            .alterUserPassword(APP_ROLE, password.toCharArray(), "scram-sha-256");
        try (Statement statement = connection.createStatement()) {
          statement.execute("alter role " + APP_ROLE + " login");
        }
      } catch (SQLException e) {
        throw new IllegalStateException("Couldn't give " + APP_ROLE + " its login.", e);
      }
      log.info("Migrations applied; {} may log in. The migration step is done.", APP_ROLE);
    };
  }
}
