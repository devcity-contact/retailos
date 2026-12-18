package com.devcity.retailos.iam.internal.web;

import com.devcity.retailos.iam.internal.service.RateLimiter;
import com.devcity.retailos.platform.error.CommonError;
import com.devcity.retailos.platform.error.ProblemWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Filter 8 of ../Doc/security.html#filters (AUTN-06): a request over its rate limit stops here with
 * {@code 429 REQ-008} and {@code Retry-After} in seconds. Sign-in requests count per client address
 * (the proxy's X-Forwarded-For, see {@code server.forward-headers-strategy}); every other {@code
 * /api} call counts per signed-in user. Sync limits per device come with the sync tasks.
 *
 * <p>It runs after the token check, so it knows the user, and before the request context is built.
 * Added to the security chain only, never as a {@code @Component}.
 */
class RateLimitFilter extends OncePerRequestFilter {

  /** Login, PIN, enrol and refresh (api.html#rate-limits). */
  static final Set<String> SIGN_IN =
      Set.of(
          "/api/v1/auth/login",
          "/api/v1/auth/pin",
          "/api/v1/devices/enroll",
          "/api/v1/auth/refresh",
          // Password reset (AUTN-14): the same limit, so it can't be used to flood an inbox.
          "/api/v1/auth/password-reset",
          "/api/v1/auth/password-reset/confirm",
          "/api/v1/auth/invitations/accept",
          // Sign-up (BIZ-01): the same limit, so it can't make shops or send e-mails in bulk.
          "/api/v1/signup",
          "/api/v1/signup/verify");

  /** A register asking for a device token (DEVC-04): the same limit as sign-in. */
  static final java.util.regex.Pattern DEVICE_TOKEN =
      java.util.regex.Pattern.compile("/api/v1/devices/[^/]+/token");

  private final RateLimiter limits;
  private final ProblemWriter problems;

  RateLimitFilter(RateLimiter limits, ProblemWriter problems) {
    this.limits = limits;
    this.problems = problems;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String path = request.getRequestURI().substring(request.getContextPath().length());
    RateLimiter.Decision decision = RateLimiter.Decision.ALLOWED;
    if ("POST".equals(request.getMethod())
        && (SIGN_IN.contains(path) || DEVICE_TOKEN.matcher(path).matches())) {
      decision = limits.signIn(request.getRemoteAddr());
    } else if (path.startsWith("/api/")
        && SecurityContextHolder.getContext().getAuthentication() != null
        && SecurityContextHolder.getContext().getAuthentication().getPrincipal()
            instanceof SignedInUser user) {
      // A register's own token has no person: its device is limited instead (DEVC-04).
      decision = limits.user(user.deviceOnly() ? user.deviceId() : user.userId());
    }
    if (!decision.allowed()) {
      response.setHeader("Retry-After", Long.toString(decision.retryAfterSeconds()));
      problems.write(request, response, CommonError.TOO_MANY_REQUESTS);
      return;
    }
    chain.doFilter(request, response);
  }
}
