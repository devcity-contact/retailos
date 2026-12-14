/**
 * Cache keys that carry the shop (TNT-03, ../Doc/security.html#tenant-isolation). There is no cache
 * yet; when a module adds one (a {@code @Cacheable} method), its key comes from {@link
 * com.devcity.retailos.platform.cache.TenantCacheKeys}, so one shop's cached rows are never served
 * to another.
 *
 * <pre>{@code
 * @Cacheable(cacheNames = "catalog.categories", keyGenerator = TenantCacheKeys.NAME)
 * public List<Category> categories() { ... }
 * }</pre>
 *
 * <p>The architecture rule {@code cache-keys-carry-the-shop} refuses a {@code @Cacheable},
 * {@code @CachePut} or {@code @CacheEvict} that names its own {@code key} or another key generator.
 * Evicting all of a cache's entries needs no key.
 */
package com.devcity.retailos.platform.cache;
