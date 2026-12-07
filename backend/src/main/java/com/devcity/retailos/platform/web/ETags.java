package com.devcity.retailos.platform.web;

import org.springframework.http.ResponseEntity;

/**
 * {@code ETag} headers from a row's {@code version} column (CORE-07). Every response with a mutable
 * resource carries one, a {@code GET} as well as the {@code PUT} that changed it, so the client
 * always has the version to send back as {@code If-Match}.
 */
public final class ETags {

  private ETags() {}

  /** A strong ETag for a version: {@code "3"}. */
  public static String of(long version) {
    if (version < 0) {
      throw new IllegalArgumentException("A version is never negative");
    }
    return "\"" + version + "\"";
  }

  /** {@code 200 OK} with the body and its {@code ETag}. */
  public static <T> ResponseEntity<T> ok(T body, long version) {
    return ResponseEntity.ok().eTag(of(version)).body(body);
  }
}
