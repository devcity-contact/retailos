package com.devcity.retailos.iam.internal.web;

import com.devcity.retailos.iam.IamError;
import com.devcity.retailos.iam.internal.service.ClientCheckService;
import com.devcity.retailos.platform.error.ProblemWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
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
 * pass. Added to the security chain only, never as a {@code @Component}.
 */
class ClientCheckFilter extends OncePerRequestFilter {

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
    if (authentication != null && authentication.getPrincipal() instanceof SignedInUser) {
      ClientCheckService.Outcome outcome = checks.check();
      switch (outcome) {
        case NO_SUCH_SHOP -> {
          response.setHeader("WWW-Authenticate", "Bearer error=\"invalid_token\"");
          problems.write(request, response, IamError.SIGN_IN_REQUIRED);
          return;
        }
        case SHOP_SUSPENDED -> {
          problems.write(request, response, outcome.error());
          return;
        }
        case ALLOWED -> {}
      }
    }
    chain.doFilter(request, response);
  }
}
