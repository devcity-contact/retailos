package com.devcity.retailos.tenancy;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.IntegrationTest;
import com.devcity.retailos.platform.web.RequestContext;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * TNT-04: the current shop's status and switched-on modules, read as {@code retailos_app} under
 * row-level security: a shop sees its own and nothing of another's, and no shop sees nothing.
 */
class TenancyApiIT extends IntegrationTest {

  @Autowired TenancyApi tenancy;

  UUID pharmacy;
  UUID grocer;

  @BeforeEach
  void shops() {
    pharmacy = newShop("Osu Pharmacy");
    grocer = newShop("Fresh Grocer");
    module(pharmacy, "PHARMACY", true);
    module(pharmacy, "GROCERY", false);
    module(grocer, "GROCERY", true);
    jdbc.sql("update tenant set status = 'SUSPENDED' where id = :id").param("id", grocer).update();
  }

  void module(UUID shop, String key, boolean enabled) {
    jdbc.sql(
            "insert into tenant_module (tenant_id, module_key, enabled) values (:shop, :key,"
                + " :enabled)")
        .param("shop", shop)
        .param("key", key)
        .param("enabled", enabled)
        .update();
  }

  Optional<TenantStatus> statusOf(UUID shop) {
    return asApp(shop, jdbc -> tenancy.status());
  }

  Set<String> modulesOf(UUID shop) {
    return asApp(shop, jdbc -> tenancy.enabledModules());
  }

  boolean enabled(UUID shop, String key) {
    return asApp(shop, jdbc -> tenancy.moduleEnabled(key));
  }

  @Test
  void aShopSeesItsOwnStatus() {
    assertThat(statusOf(pharmacy)).hasValue(TenantStatus.TRIAL);
    assertThat(statusOf(grocer)).hasValue(TenantStatus.SUSPENDED);
  }

  @Test
  void aShopSeesOnlyTheModulesItSwitchedOn() {
    assertThat(modulesOf(pharmacy)).containsExactly("PHARMACY");
    assertThat(enabled(pharmacy, "PHARMACY")).isTrue();
    assertThat(enabled(pharmacy, "GROCERY")).isFalse();
    assertThat(enabled(grocer, "PHARMACY")).isFalse();
    assertThat(modulesOf(grocer)).containsExactly("GROCERY");
  }

  @Test
  void withoutAShopThereIsNothing() {
    assertThat(statusOf(null)).isEmpty();
    assertThat(modulesOf(null)).isEmpty();
  }

  @Test
  void itNamesTheShopEvenForALoginThatBypassesRowLevelSecurity() {
    // The owner login skips RLS, as the application's own login does in some tests.
    Optional<TenantStatus> status =
        new OwnerLogin(transactionManager).asOwner(pharmacy, tenancy::status);
    Set<String> modules =
        new OwnerLogin(transactionManager).asOwner(pharmacy, tenancy::enabledModules);

    assertThat(status).hasValue(TenantStatus.TRIAL);
    assertThat(modules).containsExactly("PHARMACY");
  }

  @Test
  void aShopThatDoesNotExistHasNoStatus() {
    assertThat(statusOf(UUID.randomUUID())).isEmpty();
  }

  /** Runs work for a shop without switching to retailos_app, as the owner login. */
  record OwnerLogin(PlatformTransactionManager transactions) {

    <T> T asOwner(UUID shop, Supplier<T> work) {
      AtomicReference<T> result = new AtomicReference<>();
      RequestContext.forBackgroundWork(shop)
          .run(() ->
              result.set(
                  new TransactionTemplate(transactions)
                      .execute(status -> {
                        status.setRollbackOnly();
                        return work.get();
                      })));
      return result.get();
    }
  }
}
