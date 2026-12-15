package com.devcity.retailos.iam.internal.web;

import java.time.Duration;
import org.springframework.http.ResponseCookie;

/**
 * The refresh token's cookie for the admin web app (AUTN-10, ../Doc/security.html#tokens): {@code
 * HttpOnly}, so page scripts can't read it; {@code Secure}; {@code SameSite=Strict}, so a browser
 * never sends it from another site; and only for {@code /api/v1/auth}, where refresh and logout
 * are. The {@code __Secure-} prefix makes browsers refuse it without {@code Secure}.
 */
final class RefreshCookie {

  static final String NAME = "__Secure-retailos-refresh";
  static final String PATH = "/api/v1/auth";
  static final Duration LIFETIME = Duration.ofDays(30);

  private RefreshCookie() {}

  /** The cookie holding a new refresh token, for 30 days. */
  static String of(String token) {
    return base(token).maxAge(LIFETIME).build().toString();
  }

  /** A cookie that removes the refresh token from the browser. */
  static String cleared() {
    return base("").maxAge(Duration.ZERO).build().toString();
  }

  private static ResponseCookie.ResponseCookieBuilder base(String value) {
    return ResponseCookie.from(NAME, value)
        .httpOnly(true)
        .secure(true)
        .sameSite("Strict")
        .path(PATH);
  }
}
