package com.devcity.archfixture.sales.internal.service;

import com.devcity.retailos.platform.cache.TenantCacheKeys;
import java.util.UUID;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;

/** Bad: a cache keyed by the SKU alone serves one shop's price to another (TNT-03). */
public class PriceCache {

  @Cacheable(cacheNames = "sales.prices", key = "#sku")
  public String priceOf(UUID sku) {
    return "0";
  }

  /** Good: keyed with the shop. */
  @Cacheable(cacheNames = "sales.prices", keyGenerator = TenantCacheKeys.NAME)
  public String keyedPriceOf(UUID sku) {
    return "0";
  }

  /** Good: clearing the whole cache needs no key. */
  @CacheEvict(cacheNames = "sales.prices", allEntries = true)
  public void clear() {}
}
