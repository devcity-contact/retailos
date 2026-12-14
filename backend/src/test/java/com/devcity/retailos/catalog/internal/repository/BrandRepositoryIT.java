package com.devcity.retailos.catalog.internal.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devcity.retailos.IntegrationTest;
import com.devcity.retailos.catalog.internal.model.Brand;
import com.devcity.retailos.testdata.TestShop;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * DB-12's JPA example, as the application's database role: Hibernate checked {@link Brand} against
 * the schema at start-up ({@code ddl-auto: validate}); saving fills in the shop, the audit columns
 * and the version from the context; an update raises the version; and a shop sees only its own
 * brands, with no tenant filter in the repository (INV-01, TNT-02).
 */
class BrandRepositoryIT extends IntegrationTest {

  @Autowired BrandRepository brands;

  UUID shopA;
  UUID shopB;
  UUID user;

  @BeforeEach
  void twoShops() {
    TestShop pharmacy = aShop("City Pharmacy & Mart");
    shopA = pharmacy.tenant();
    shopB = aShop("Hill Grocers", "KDY01").tenant();
    user = pharmacy.user("Kumari Silva");
  }

  @Test
  void savingFillsInTheShopTheAuditColumnsAndTheVersion() {
    Brand saved = asUser(shopA, user, () -> brands.saveAndFlush(new Brand("  Panadol ")));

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
        asUser(
            shopA,
            user,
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
        asUser(
            shopA,
            user,
            () -> {
              brands.saveAndFlush(new Brand("Panadol"));
              Brand old = new Brand("Siddhalepa");
              old.archive(Instant.parse("2026-12-01T00:00:00Z"));
              brands.saveAndFlush(old);
              return brands.findByArchivedAtIsNullOrderByName().stream()
                  .map(Brand::getName)
                  .toList();
            });
    Long seenByB = asUser(shopB, user, () -> brands.count());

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
}
