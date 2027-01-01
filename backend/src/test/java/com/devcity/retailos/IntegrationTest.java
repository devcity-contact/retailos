package com.devcity.retailos;

import com.devcity.retailos.platform.web.RequestContext;
import com.devcity.retailos.testdata.TestShop;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * The base of a test that needs the database (TEST-01, ../Doc/dev-guide.html#testing): the whole
 * application, without a web server, against one PostgreSQL 18 started once for every test class
 * that extends this, with the migrations applied.
 *
 * <p>The container is a static field started here, not a {@code @Container}: JUnit would stop that
 * after each class. {@code @ServiceConnection} points the datasource at it, and because every
 * subclass has the same configuration, Spring starts the application once and reuses it. Ryuk
 * removes the container when the test run ends.
 *
 * <p>The database is shared, so a test makes its own shops ({@link #newShop}) and asserts only on
 * them, and does the application's work in {@link #asApp}, which rolls back. A test that changes
 * the schema, needs a web server or starts its own application doesn't extend this.
 *
 * <p>Rows a test sets up are written by the container's owner login, which bypasses row-level
 * security; what it checks runs as {@code retailos_app}, the role the application uses in
 * production (DB-02), with the shop set the way a request sets it (TNT-02).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
public abstract class IntegrationTest {

  /**
   * Room for every application the test run keeps: Spring caches each distinct test configuration's
   * application, each with a pool of up to 10 connections, and the default of 100 runs out once
   * there are about ten of them. fsync stays off, as Testcontainers sets it. The write-ahead log is
   * kept to 256 MB: the 50,000-product search test (CATL-10) writes 250,000 products, and the 1 GB
   * default filled a small Docker disk.
   */
  @ServiceConnection
  protected static final PostgreSQLContainer POSTGRES =
      new PostgreSQLContainer("postgres:18-alpine")
          .withCommand(
              "postgres",
              "-c",
              "fsync=off",
              "-c",
              "max_connections=400",
              "-c",
              "max_wal_size=256MB");

  static {
    POSTGRES.start();
  }

  @Autowired protected JdbcClient jdbc;

  @Autowired protected PlatformTransactionManager transactionManager;

  /**
   * A new shop with a branch ({@code CMB01}), a register and a stock location, written by the owner
   * login; every test makes its own (TEST-02). Ask it for products, batches, shifts and sales.
   */
  protected TestShop aShop(String name) {
    return TestShop.create(jdbc, name, "CMB01");
  }

  /** Like {@link #aShop(String)}, with its own branch code, e.g. {@code KDY01}. */
  protected TestShop aShop(String name, String branchCode) {
    return TestShop.create(jdbc, name, branchCode);
  }

  /** A new shop with nothing in it but itself, written by the owner login. */
  protected UUID newShop(String name) {
    return jdbc.sql("insert into tenant (name) values (:name) returning id")
        .param("name", name)
        .query(UUID.class)
        .single();
  }

  /**
   * Runs the work as the application does for the shop ({@code null} for none): as {@code
   * retailos_app}, with the shop set by the transaction manager from the {@link RequestContext}
   * (TNT-02), in a transaction that is rolled back.
   */
  protected <T> T asApp(UUID tenant, Function<JdbcClient, T> work) {
    return inContext(RequestContext.forBackgroundWork(tenant), () -> work.apply(jdbc));
  }

  /**
   * Like {@link #asApp}, for a signed-in user of the shop, so that what the application records as
   * done by someone (created_by, updated_by) is filled in.
   */
  protected <T> T asUser(UUID tenant, UUID user, Supplier<T> work) {
    return inContext(RequestContext.forBackgroundWork(tenant).signedIn(tenant, user, null), work);
  }

  private <T> T inContext(RequestContext context, Supplier<T> work) {
    AtomicReference<T> result = new AtomicReference<>();
    context.run(() ->
        result.set(
            new TransactionTemplate(transactionManager)
                .execute(status -> {
                  status.setRollbackOnly();
                  jdbc.sql("set local role retailos_app").update();
                  return work.get();
                })));
    return result.get();
  }
}
