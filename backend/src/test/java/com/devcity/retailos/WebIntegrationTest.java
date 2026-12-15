package com.devcity.retailos;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * The whole application on a random port, logged in to the database as production's is: every
 * connection of its pool switches to {@code retailos_app} (DB-02), so row-level security applies to
 * every request as it would in production. The owner login other tests use skips it. Flyway keeps
 * the owner login, and a test writes its set-up rows through {@link #owner}; {@link #asApp} still
 * works as in {@link IntegrationTest}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public abstract class WebIntegrationTest extends IntegrationTest {

  @DynamicPropertySource
  static void asTheApplicationsRole(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.hikari.connection-init-sql", () -> "set role retailos_app");
    registry.add("spring.flyway.user", POSTGRES::getUsername);
    registry.add("spring.flyway.password", POSTGRES::getPassword);
  }

  /** The owner login, for rows a test sets up; the application's own login can't write them. */
  protected static final JdbcClient owner =
      JdbcClient.create(
          new DriverManagerDataSource(
              POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));

  @LocalServerPort protected int port;
}
