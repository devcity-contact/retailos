package com.devcity.retailos.iam.internal.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.platform.web.RequestContext;
import com.devcity.retailos.platform.web.RequestIdFilter;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * TNT-01: after the token check, the rest of the request runs with the request context signed in as
 * the token's shop, user and branch; without a signed-in user it has no shop.
 */
class ContextFilterTest {

  final UUID user = UUID.randomUUID();
  final UUID shop = UUID.randomUUID();
  final UUID branch = UUID.randomUUID();

  @AfterEach
  void signOut() {
    SecurityContextHolder.clearContext();
  }

  RequestContext contextSeenByTheController() throws Exception {
    AtomicReference<RequestContext> seen = new AtomicReference<>();
    HttpServlet controller =
        new HttpServlet() {
          @Override
          protected void service(HttpServletRequest request, HttpServletResponse response) {
            seen.set(RequestContext.current().orElse(null));
          }
        };
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/anything");
    new MockFilterChain(controller, new RequestIdFilter(), new ContextFilter())
        .doFilter(request, new MockHttpServletResponse());
    return seen.get();
  }

  @Test
  void theRequestRunsAsTheTokensShopUserAndBranch() throws Exception {
    SignedInUser signedIn = new SignedInUser(user, shop, branch, null, List.of(), 0, "jti", false);
    Jwt token = Jwt.withTokenValue("t").header("alg", "ES256").subject(user.toString()).build();
    SecurityContextHolder.getContext()
        .setAuthentication(new ApiSecurityConfiguration.SignedInAuthentication(signedIn, token));

    RequestContext context = contextSeenByTheController();

    assertThat(context.tenantId()).isEqualTo(shop);
    assertThat(context.userId()).isEqualTo(user);
    assertThat(context.branchId()).isEqualTo(branch);
    assertThat(context.requestId()).isNotBlank();
  }

  @Test
  void withoutASignedInUserThereIsNoShop() throws Exception {
    RequestContext context = contextSeenByTheController();

    assertThat(context.tenantId()).isNull();
    assertThat(context.userId()).isNull();
  }
}
