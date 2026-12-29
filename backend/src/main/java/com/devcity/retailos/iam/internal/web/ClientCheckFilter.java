package com.devcity.retailos.iam.internal.web;

import com.devcity.retailos.iam.IamError;
import com.devcity.retailos.iam.internal.service.ClientCheckService;
import com.devcity.retailos.platform.error.ProblemWriter;
import com.devcity.retailos.platform.web.RequestContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Filter 10 of ../Doc/security.html#filters: whether the signed-in caller may go on. For now the
 * shop's account (TNT-04): a suspended shop gets {@code 403 TEN-001}, and a token for a shop that
 * doesn't exist gets {@code 401 AUTH-001}, as any token that isn't valid does. The device, app
 * version and lock checks join it with the DEVC tasks.
 *
 * <p>It runs after {@link ContextFilter}, so the request context has the token's shop and the
 * status is read under row-level security. Requests without a signed-in user (the JWKS, sign-in)
 * pass. A token whose version is no longer the person's gets {@code 401} too (AUTN-12). A token
 * that only sets up two-step sign-in gets {@code 403 AUTH-007} for anything but the two setup
 * requests (AUTN-08). Added to the security chain only, never as a {@code @Component}.
 */
class ClientCheckFilter extends OncePerRequestFilter {

  /**
   * Where a register's own token, with no one signed in, is accepted (DEVC-04): staff PIN sign-in,
   * the people who may do it (REGA-04), and sync. Everything else needs a person: {@code 403
   * AUTH-013}.
   */
  static boolean deviceWorksAlone(String method, String path) {
    return ("POST".equals(method) && "/api/v1/auth/pin".equals(path))
        || ("GET".equals(method) && "/api/v1/auth/pin/staff".equals(path))
        || path.startsWith("/sync/");
  }

  /**
   * Whether a request would change something a shop locked after its grace period may not (BIZ-07):
   * any write but signing in and out, register sync (sales already rung up always sync) and a
   * register's device token. Reads always work.
   */
  static boolean changesLockedShop(String method, String path) {
    if ("GET".equals(method) || "HEAD".equals(method) || "OPTIONS".equals(method)) {
      return false;
    }
    return !(path.startsWith("/api/v1/auth/")
        || path.startsWith("/sync/")
        || DEVICE_TOKEN.matcher(path).matches());
  }

  private static final Pattern DEVICE_TOKEN = Pattern.compile("/api/v1/devices/[^/]+/token");

  private final ClientCheckService checks;
  private final ProblemWriter problems;

  ClientCheckFilter(ClientCheckService checks, ProblemWriter problems) {
    this.checks = checks;
    this.problems = problems;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    var authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication != null && authentication.getPrincipal() instanceof SignedInUser user) {
      String path = request.getRequestURI().substring(request.getContextPath().length());
      if (user.twoStepSetupOnly()
          && !("POST".equals(request.getMethod()) && TwoStepController.PATHS.contains(path))) {
        // Only two-step setup until it is done (AUTN-08).
        problems.write(request, response, IamError.TWO_STEP_SETUP_REQUIRED);
        return;
      }
      // A token bound to a device comes with that device's X-Device-Id, and the header only with
      // such a token: a register's id that the token doesn't vouch for never reaches the audit
      // log (DEVC-04).
      UUID header = RequestContext.current().map(RequestContext::deviceId).orElse(null);
      if (!Objects.equals(header, user.deviceId())) {
        response.setHeader("WWW-Authenticate", "Bearer error=\"invalid_token\"");
        problems.write(request, response, IamError.SIGN_IN_REQUIRED);
        return;
      }
      if (user.deviceOnly() && !deviceWorksAlone(request.getMethod(), path)) {
        problems.write(request, response, IamError.PERSON_REQUIRED);
        return;
      }
      ClientCheckService.Outcome outcome =
          checks.check(
              user.tenantId(),
              user.userId(),
              user.tokenVersion(),
              changesLockedShop(request.getMethod(), path));
      switch (outcome) {
        case NO_SUCH_SHOP, STALE_TOKEN -> {
          response.setHeader("WWW-Authenticate", "Bearer error=\"invalid_token\"");
          problems.write(request, response, IamError.SIGN_IN_REQUIRED);
          return;
        }
        case SHOP_SUSPENDED, SHOP_LOCKED -> {
          problems.write(request, response, outcome.error());
          return;
        }
        case ALLOWED -> {}
      }
    }
    chain.doFilter(request, response);
  }
}
