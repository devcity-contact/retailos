package com.devcity.retailos.platform.database;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.platform.web.RequestContext;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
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
 * TNT-02: every transaction starts with the shop of the {@link RequestContext} set for row-level
 * security, only for that transaction, and with no shop when there is none, so it sees nothing
 * (INV-01). The application's one transaction manager is {@link TenantTransactionManager}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Testcontainers
class TenantTransactionsIT {

  @Container @ServiceConnection
  static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

  @Autowired JdbcClient jdbc;

  @Autowired PlatformTransactionManager transactionManager;

  @Test
  void theApplicationUsesTheTenantTransactionManager() {
    assertThat(transactionManager).isInstanceOf(TenantTransactionManager.class);
  }

  @Test
  void aTransactionSeesTheShopOfItsContext() {
    UUID shop = UUID.randomUUID();

    String seen = inContext(RequestContext.forBackgroundWork(shop), this::tenantInTransaction);

    assertThat(seen).isEqualTo(shop.toString());
  }

  @Test
  void aTransactionWithoutAShopHasNone() {
    assertThat(tenantInTransaction()).isEmpty();
    assertThat(inContext(RequestContext.forBackgroundWork(null), this::tenantInTransaction))
        .isEmpty();
  }

  @Test
  void theShopLastsOnlyUntilTheTransactionEnds() {
    UUID shop = UUID.randomUUID();
    inContext(RequestContext.forBackgroundWork(shop), this::tenantInTransaction);

    // Outside any transaction, on whichever pooled connection: no shop is left behind.
    String after =
        jdbc.sql("select coalesce(current_setting('app.tenant_id', true), '')")
            .query(String.class)
            .single();

    assertThat(after).isEmpty();
  }

  @Test
  void eachShopsTransactionSeesOnlyThatShop() {
    UUID shopA = UUID.randomUUID();
    UUID shopB = UUID.randomUUID();

    String a = inContext(RequestContext.forBackgroundWork(shopA), this::tenantInTransaction);
    String b = inContext(RequestContext.forBackgroundWork(shopB), this::tenantInTransaction);

    assertThat(a).isEqualTo(shopA.toString());
    assertThat(b).isEqualTo(shopB.toString());
  }

  String tenantInTransaction() {
    return new TransactionTemplate(transactionManager)
        .execute(status ->
            jdbc.sql("select coalesce(current_setting('app.tenant_id', true), '')")
                .query(String.class)
                .single());
  }

  static <T> T inContext(RequestContext context, Supplier<T> work) {
    AtomicReference<T> result = new AtomicReference<>();
    context.run(() -> result.set(work.get()));
    return result.get();
  }
}
