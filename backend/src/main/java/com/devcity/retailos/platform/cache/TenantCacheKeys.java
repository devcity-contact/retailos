package com.devcity.retailos.platform.cache;

import com.devcity.retailos.platform.web.RequestContext;
import java.lang.reflect.Method;
import java.util.UUID;
import org.springframework.cache.interceptor.KeyGenerator;
import org.springframework.cache.interceptor.SimpleKeyGenerator;
import org.springframework.stereotype.Component;

/**
 * Makes every cache key carry the shop of the current {@link RequestContext} (TNT-03): the same
 * arguments for two shops are two entries. The shop is the one row-level security uses for the same
 * call, so an entry holds exactly what that shop's queries could see; without a shop (no signed-in
 * user, or a job for no shop) the key has none, and such queries see no shop's rows.
 */
@Component(TenantCacheKeys.NAME)
public class TenantCacheKeys implements KeyGenerator {

  /** The bean name every cache annotation names as its {@code keyGenerator}. */
  public static final String NAME = "tenantCacheKeys";

  @Override
  public Object generate(Object target, Method method, Object... params) {
    return new Key(
        RequestContext.current().map(RequestContext::tenantId).orElse(null),
        SimpleKeyGenerator.generateKey(params));
  }

  /**
   * A cache key: the shop, or {@code null} for none, and the arguments as Spring would key them.
   */
  public record Key(UUID tenantId, Object arguments) {}
}
