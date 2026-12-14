package com.devcity.retailos.platform.cache;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.platform.id.Ids;
import com.devcity.retailos.platform.web.RequestContext;
import java.lang.reflect.Method;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/** TNT-03: the same arguments for two shops are two cache entries. */
class TenantCacheKeysTest {

  final TenantCacheKeys keys = new TenantCacheKeys();
  final Method method = Object.class.getMethods()[0];

  Object keyAs(UUID shop, Object... arguments) {
    AtomicReference<Object> key = new AtomicReference<>();
    RequestContext.forBackgroundWork(shop)
        .run(() -> key.set(keys.generate(this, method, arguments)));
    return key.get();
  }

  @Test
  void theSameArgumentsForTwoShopsAreTwoKeys() {
    UUID sku = Ids.newId();

    assertThat(keyAs(Ids.newId(), sku)).isNotEqualTo(keyAs(Ids.newId(), sku));
  }

  @Test
  void theSameShopAndArgumentsAreOneKey() {
    UUID shop = Ids.newId();
    UUID sku = Ids.newId();

    assertThat(keyAs(shop, sku, "en")).isEqualTo(keyAs(shop, sku, "en"));
    assertThat(keyAs(shop, sku, "en")).isNotEqualTo(keyAs(shop, sku, "si"));
  }

  @Test
  void withoutAShopTheKeyHasNone() {
    Object key = keys.generate(this, method, "x");

    assertThat(((TenantCacheKeys.Key) key).tenantId()).isNull();
    assertThat(key).isNotEqualTo(keyAs(Ids.newId(), "x"));
  }
}
