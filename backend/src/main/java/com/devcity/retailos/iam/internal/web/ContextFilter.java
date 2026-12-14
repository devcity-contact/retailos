package com.devcity.retailos.iam.internal.web;

import com.devcity.retailos.platform.web.RequestContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * The shop comes only from the signed token (TNT-01, ../Doc/security.html#request-context, filter
 * 9): after the token is checked, the rest of the request runs with the request context signed in
 * as the token's shop ({@code tid}), user ({@code sub}) and branch ({@code bid}). Every transaction
 * then sets that shop for row-level security (TNT-02), and every log line carries it. Nothing about
 * the shop is read from a URL, a parameter or a body.
 *
 * <p>Without a signed-in user (the JWKS, sign-in) the context stays without a shop, and a query
 * sees no shop's rows. Added to the security chain only, never as a {@code @Component}: Spring Boot
 * would also run it as a plain servlet filter, outside security.
 */
class ContextFilter extends OncePerRequestFilter {

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    RequestContext context = RequestContext.of(request);
    if (context != null
        && authentication != null
        && authentication.getPrincipal() instanceof SignedInUser user) {
      context
          .signedIn(user.tenantId(), user.userId(), user.branchId())
          .runFor(request, () -> chain.doFilter(request, response));
    } else {
      chain.doFilter(request, response);
    }
  }
}
