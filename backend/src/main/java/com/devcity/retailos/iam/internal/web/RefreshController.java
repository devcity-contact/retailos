package com.devcity.retailos.iam.internal.web;

import com.devcity.retailos.iam.IamError;
import com.devcity.retailos.iam.internal.service.SessionService;
import com.devcity.retailos.platform.error.DomainException;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Instant;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The refresh cookie's endpoints. {@code POST /api/v1/auth/refresh} trades it for a new access
 * token (AUTN-09, AUTN-10); {@code POST /api/v1/auth/logout} revokes it (AUTN-11). The cookie is
 * used up and replaced every time. Open without an access token (that is what it gives) and rate
 * limited as a sign-in (AUTN-06).
 *
 * <p>Requests from other sites are refused. The cookie is {@code SameSite=Strict}, so another
 * site's page can't make the browser send it, and the request's {@code Origin} must be the admin
 * web app's (403 {@code AUTH-008}). A check of the origin rather than a CSRF token: the app and the
 * API are on different origins, so the app couldn't read a token cookie the API sets.
 */
@RestController
class RefreshController {

  private final SessionService sessions;
  private final AdminOrigin adminOrigin;

  RefreshController(SessionService sessions, AdminOrigin adminOrigin) {
    this.sessions = sessions;
    this.adminOrigin = adminOrigin;
  }

  @PostMapping(path = "/api/v1/auth/refresh", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("permitAll()")
  public ResponseEntity<RefreshedView> refresh(
      @CookieValue(name = RefreshCookie.NAME, required = false) String token,
      @RequestHeader(name = HttpHeaders.ORIGIN, required = false) String origin,
      @RequestHeader(name = HttpHeaders.USER_AGENT, required = false) String userAgent,
      HttpServletResponse response) {
    adminOrigin.require(origin);
    // Refused or not, the old cookie is no use any more: the answer replaces or removes it.
    response.addHeader(HttpHeaders.SET_COOKIE, RefreshCookie.cleared());
    if (token == null || token.isBlank()) {
      throw new DomainException(IamError.SIGN_IN_REQUIRED);
    }
    SessionService.Refreshed refreshed = sessions.refresh(token, userAgent);
    response.setHeader(HttpHeaders.SET_COOKIE, RefreshCookie.of(refreshed.refreshToken()));
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(
            new RefreshedView(
                refreshed.accessToken().value(), "Bearer", refreshed.accessToken().expiresAt()));
  }

  /**
   * Signs out (AUTN-11): revokes this sign-in's refresh tokens and removes the cookie. Needs the
   * access token, and the admin web app's {@code Origin} like refresh. Always {@code 204}, also
   * without a cookie or with one that isn't the caller's, which then stays as it is.
   */
  @PostMapping(path = "/api/v1/auth/logout")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @PreAuthorize("isAuthenticated()")
  public ResponseEntity<Void> signOut(
      @AuthenticationPrincipal SignedInUser user,
      @CookieValue(name = RefreshCookie.NAME, required = false) String token,
      @RequestHeader(name = HttpHeaders.ORIGIN, required = false) String origin) {
    adminOrigin.require(origin);
    if (token != null && !token.isBlank()) {
      sessions.signOut(user.userId(), token);
    }
    return ResponseEntity.noContent()
        .header(HttpHeaders.SET_COOKIE, RefreshCookie.cleared())
        .build();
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
