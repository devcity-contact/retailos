package com.devcity.retailos.platform.storage;

import com.devcity.retailos.platform.web.RequestContext;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Where a shop's files are (CATL-07, INV-01): every key under {@code tenants/{tenantId}/}. A key is
 * one or more parts of letters, digits, dot, dash and underscore, joined by {@code /}; a part that
 * is {@code .} or {@code ..}, an empty part, a leading {@code /} or a key over 400 characters is
 * refused, so a key never leaves its shop.
 */
public final class StorageKeys {

  private static final Pattern KEY = Pattern.compile("[A-Za-z0-9._-]+(/[A-Za-z0-9._-]+)*");
  private static final Pattern DOTS = Pattern.compile("(^|/)\\.{1,2}(/|$)");

  private StorageKeys() {}

  /**
   * The full key of a shop's file.
   *
   * @throws IllegalArgumentException for a key that isn't one
   */
  public static String of(UUID tenantId, String key) {
    if (tenantId == null) {
      throw new IllegalStateException("No shop: files are kept per shop");
    }
    if (key == null || key.length() > 400 || !KEY.matcher(key).matches()) {
      throw new IllegalArgumentException("Not a file key: letters, digits, . - _ and /");
    }
    if (DOTS.matcher(key).find()) {
      throw new IllegalArgumentException("Not a file key: no . or .. parts");
    }
    return "tenants/" + tenantId + "/" + key;
  }

  /**
   * The full key of the current shop's file.
   *
   * @throws IllegalStateException when the work has no shop
   */
  static String ofCurrentShop(String key) {
    return of(RequestContext.current().map(RequestContext::tenantId).orElse(null), key);
  }
}
