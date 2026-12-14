package com.devcity.retailos.catalog.internal.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devcity.retailos.catalog.internal.model.Brand;
import com.devcity.retailos.platform.web.RequestContext;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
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
 * DB-12's JPA example, as the application's database role: Hibernate checked {@link Brand} against
 * the schema at start-up ({@code ddl-auto: validate}); saving fills in the shop, the audit columns
 * and the version from the context; an update raises the version; and a shop sees only its own
 * brands, with no tenant filter in the repository (INV-01, TNT-02).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Testcontainers
class BrandRepositoryIT {

  @Container @ServiceConnection
  static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

  @Autowired BrandRepository brands;

  @Autowired JdbcClient jdbc;

  @Autowired PlatformTransactionManager transactionManager;

  UUID shopA;
  UUID shopB;
  UUID user;

  @BeforeEach
  void twoShops() {
    shopA =
        jdbc.sql("insert into tenant (name) values ('City Pharmacy & Mart') returning id")
            .query(UUID.class)
            .single();
    shopB =
        jdbc.sql("insert into tenant (name) values ('Hill Grocers') returning id")
            .query(UUID.class)
            .single();
    user =
        jdbc.sql("insert into app_user (tenant_id, full_name) values (:t, 'Kumari') returning id")
            .param("t", shopA)
            .query(UUID.class)
            .single();
  }

  @Test
  void savingFillsInTheShopTheAuditColumnsAndTheVersion() {
    Brand saved = inShop(shopA, () -> brands.saveAndFlush(new Brand("  Panadol ")));

    assertThat(saved.getName()).isEqualTo("Panadol");
    assertThat(saved.getTenantId()).isEqualTo(shopA);
    assertThat(saved.getCreatedBy()).isEqualTo(user);
    assertThat(saved.getCreatedAt()).isNotNull();
    assertThat(saved.getVersion()).isZero();
    assertThat(saved.getUpdatedAt()).isNull();
  }

  @Test
  void anUpdateRaisesTheVersionAndRecordsWhoAndWhen() {
    Brand updated =
        inShop(
            shopA,
            () -> {
              Brand brand = brands.saveAndFlush(new Brand("Panadol"));
              brand.rename("Panadol Extra");
              return brands.saveAndFlush(brand);
            });

    assertThat(updated.getVersion()).isEqualTo(1L);
    assertThat(updated.getUpdatedBy()).isEqualTo(user);
    assertThat(updated.getUpdatedAt()).isNotNull();
  }

  @Test
  void aShopSeesOnlyItsOwnBrands() {
    List<String> seen =
        inShop(
            shopA,
            () -> {
              brands.saveAndFlush(new Brand("Panadol"));
              Brand old = new Brand("Siddhalepa");
              old.archive(Instant.parse("2026-12-01T00:00:00Z"));
              brands.saveAndFlush(old);
              return brands.findByArchivedAtIsNullOrderByName().stream()
                  .map(Brand::getName)
                  .toList();
            });
    Long seenByB = inShop(shopB, () -> brands.count());

    assertThat(seen).containsExactly("Panadol");
    assertThat(seenByB).isZero();
  }

  @Test
  void savingWithoutAShopFails() {
    assertThatThrownBy(() ->
            new TransactionTemplate(transactionManager)
                .execute(status -> brands.saveAndFlush(new Brand("Panadol"))))
        .hasRootCauseInstanceOf(IllegalStateException.class)
        .rootCause()
        .hasMessageContaining("without a shop");
  }

  /**
   * Runs the work for a signed-in user of the shop, as retailos_app, in a transaction that is
   * rolled back.
   */
  <T> T inShop(UUID tenant, Supplier<T> work) {
    AtomicReference<T> result = new AtomicReference<>();
    RequestContext.forBackgroundWork(tenant)
        .signedIn(tenant, user, null)
        .run(() ->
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
