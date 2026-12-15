package com.devcity.retailos.iam.internal.web;

import com.devcity.retailos.iam.IamError;
import com.devcity.retailos.iam.internal.service.SessionService;
import com.devcity.retailos.platform.config.RetailOsProperties;
import com.devcity.retailos.platform.error.DomainException;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * A new access token for the refresh cookie (AUTN-09, AUTN-10): {@code POST /api/v1/auth/refresh}.
 * The cookie is used up and replaced every time. Open without an access token (that is what it
 * gives) and rate limited as a sign-in (AUTN-06).
 *
 * <p>Requests from other sites are refused. The cookie is {@code SameSite=Strict}, so another
 * site's page can't make the browser send it, and the request's {@code Origin} must be the admin
 * web app's (403 {@code AUTH-008}). A check of the origin rather than a CSRF token: the app and the
 * API are on different origins, so the app couldn't read a token cookie the API sets.
 */
@RestController
class RefreshController {

  private final SessionService sessions;
  private final List<String> adminOrigins;

  RefreshController(SessionService sessions, RetailOsProperties properties) {
    this.sessions = sessions;
    this.adminOrigins =
        properties.web().allowedOrigins().stream().map(RefreshController::origin).toList();
  }

  @PostMapping(path = "/api/v1/auth/refresh", produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<RefreshedView> refresh(
      @CookieValue(name = RefreshCookie.NAME, required = false) String token,
      @RequestHeader(name = HttpHeaders.ORIGIN, required = false) String origin,
      HttpServletResponse response) {
    if (origin == null || !adminOrigins.contains(origin)) {
      throw new DomainException(IamError.CROSS_SITE_REFUSED);
    }
    // Refused or not, the old cookie is no use any more: the answer replaces or removes it.
    response.addHeader(HttpHeaders.SET_COOKIE, RefreshCookie.cleared());
    if (token == null || token.isBlank()) {
      throw new DomainException(IamError.SIGN_IN_REQUIRED);
    }
    SessionService.Refreshed refreshed = sessions.refresh(token);
    response.setHeader(HttpHeaders.SET_COOKIE, RefreshCookie.of(refreshed.refreshToken()));
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(
            new RefreshedView(
                refreshed.accessToken().value(), "Bearer", refreshed.accessToken().expiresAt()));
  }

  private static String origin(URI uri) {
    String text = uri.toString();
    return text.endsWith("/") ? text.substring(0, text.length() - 1) : text;
  }

  /**
   * A new access token.
   *
   * @param accessToken the access token for {@code Authorization: Bearer}; keep it in memory only
   * @param tokenType always Bearer
   * @param expiresAt when it stops working, 10 minutes from now
   */
  record RefreshedView(String accessToken, String tokenType, Instant expiresAt) {}
}
