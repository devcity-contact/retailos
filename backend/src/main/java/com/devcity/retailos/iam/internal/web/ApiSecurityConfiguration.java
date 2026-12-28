package com.devcity.retailos.iam.internal.web;

import com.devcity.retailos.iam.IamError;
import com.devcity.retailos.iam.internal.service.AccessTokens;
import com.devcity.retailos.iam.internal.service.ClientCheckService;
import com.devcity.retailos.iam.internal.service.RateLimiter;
import com.devcity.retailos.iam.internal.service.SigningKeys;
import com.devcity.retailos.platform.config.RetailOsProperties;
import com.devcity.retailos.platform.error.ProblemWriter;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * Every {@code /api} and {@code /sync} request checks its access token (AUTN-05,
 * ../Doc/security.html#request-pipeline, filters 4–7 and 11): Spring Security's resource server,
 * stateless, verifying the token against this application's own signing keys (no HTTP fetch of the
 * JWKS), ES256 only, issuer {@code retailos}, not expired. A valid token becomes a {@link
 * SignedInUser}; a missing or invalid one gets {@code 401 AUTH-001} as Problem Details.
 *
 * <p>Open without a token: the JWKS, and the sign-in, refresh and enrol requests that hand tokens
 * out (their endpoints come with AUTN-07, AUTN-09 and DEVC-03). Everything else needs one. Paths
 * outside {@code /api} and {@code /sync} (the OpenAPI documents, Swagger UI where it is on, the
 * error page) are not this chain's; health checks are on the management port.
 *
 * <p>After the token check, {@link RateLimitFilter} stops a caller over its rate limit (AUTN-06),
 * {@link ContextFilter} runs the rest of the request as the token's shop, user and branch (TNT-01),
 * and {@link ClientCheckFilter} stops a suspended shop (TNT-04) and a token whose version is no
 * longer the person's (AUTN-12). The refresh cookie's endpoints check the Origin (AdminOrigin,
 * AUTN-10). Device and app checks join the chain with the DEVC tasks.
 */
@Configuration(proxyBeanMethods = false)
// Only where requests arrive: the database tests start the application without a web server.
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class ApiSecurityConfiguration {

  /** The requests that may come without a token. */
  static final String JWKS = "/api/v1/.well-known/jwks.json";

  static final String[] SIGN_IN = {
    "/api/v1/auth/login",
    "/api/v1/auth/refresh",
    "/api/v1/devices/enroll",
    // A register proving itself with its key for a device token (DEVC-04).
    "/api/v1/devices/*/token",
    "/api/v1/auth/password-reset",
    "/api/v1/auth/password-reset/confirm",
    "/api/v1/auth/invitations/accept",
    // Sign-up and confirming the new owner's e-mail (BIZ-01).
    "/api/v1/signup",
    "/api/v1/signup/verify"
  };

  @Bean
  JwtDecoder jwtDecoder(SigningKeys keys) {
    // Read the keys on every check, so a key loaded at start-up is never stale in a cache.
    JWKSource<SecurityContext> ours = (selector, context) -> selector.select(keys.publicKeys());
    DefaultJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();
    processor.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.ES256, ours));
    // Spring's validators below check the claims, so Nimbus doesn't check them twice.
    processor.setJWTClaimsSetVerifier((claims, context) -> {});
    NimbusJwtDecoder decoder = new NimbusJwtDecoder(processor);
    decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(AccessTokens.ISSUER));
    return decoder;
  }

  /**
   * CORS for the admin web app (filter 5): only its origins, with credentials so the browser sends
   * the refresh cookie (AUTN-10), and only the headers the API reads and the app needs to see.
   * Registers aren't browsers and need none. HARD-01 reviews it with the other hardening.
   */
  @Bean
  CorsConfigurationSource corsConfigurationSource(RetailOsProperties properties) {
    CorsConfiguration admin = new CorsConfiguration();
    admin.setAllowedOrigins(
        properties.web().allowedOrigins().stream()
            .map(uri -> uri.toString().replaceAll("/$", ""))
            .toList());
    admin.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE"));
    admin.setAllowedHeaders(
        List.of(
            "Authorization",
            "Content-Type",
            "Accept",
            "Accept-Language",
            "If-Match",
            "X-Request-Id",
            "traceparent"));
    admin.setExposedHeaders(List.of("ETag", "Location", "Retry-After", "X-Request-Id"));
    admin.setAllowCredentials(true);
    admin.setMaxAge(Duration.ofHours(1));
    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
    source.registerCorsConfiguration("/api/**", admin);
    return source;
  }

  @Bean
  SecurityFilterChain apiChain(
      HttpSecurity http, ProblemWriter problems, ClientCheckService checks, RateLimiter limits)
      throws Exception {
    AuthenticationEntryPoint signInRequired =
        (request, response, failure) -> {
          // RFC 6750: say a bearer token is needed, and whether the one sent was bad. The
          // failure's details stay in the server: they can describe the token.
          response.setHeader(
              "WWW-Authenticate",
              failure instanceof OAuth2AuthenticationException
                  ? "Bearer error=\"invalid_token\""
                  : "Bearer");
          problems.write(request, response, IamError.SIGN_IN_REQUIRED);
        };
    http.securityMatcher("/api/**", "/sync/**")
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .cors(Customizer.withDefaults())
        // Bearer tokens only, which a browser never sends by itself. The refresh cookie's
        // endpoints get a CSRF check when the cookie arrives (AUTN-10).
        .csrf(c -> c.disable())
        .oauth2ResourceServer(o ->
            o.jwt(j -> j.jwtAuthenticationConverter(ApiSecurityConfiguration::signedIn))
                .authenticationEntryPoint(signInRequired))
        .exceptionHandling(e -> e.authenticationEntryPoint(signInRequired))
        // 8: over a rate limit, 429 with Retry-After (AUTN-06).
        .addFilterAfter(
            new RateLimitFilter(limits, problems), BearerTokenAuthenticationFilter.class)
        // 9: the rest of the request runs as the token's shop, user and branch (TNT-01).
        .addFilterAfter(new ContextFilter(), RateLimitFilter.class)
        // 10: a suspended shop stops here (TNT-04); device and app checks join it (DEVC).
        .addFilterAfter(new ClientCheckFilter(checks, problems), ContextFilter.class)
        .authorizeHttpRequests(a ->
            a.requestMatchers(HttpMethod.GET, JWKS)
                .permitAll()
                .requestMatchers(HttpMethod.POST, SIGN_IN)
                .permitAll()
                .anyRequest()
                .authenticated());
    return http.build();
  }

  /** A checked token's claims as the request's principal; a token missing one is refused. */
  static AbstractAuthenticationToken signedIn(Jwt jwt) {
    SignedInUser user;
    try {
      if (AccessTokens.DEVICE_SCOPE.equals(jwt.getClaimAsString(AccessTokens.SCOPE_CLAIM))) {
        // A register's own token (DEVC-04): no person; its device and branch are required.
        UUID device = UUID.fromString(jwt.getClaimAsString("did"));
        UUID branch = UUID.fromString(jwt.getClaimAsString("bid"));
        return new SignedInAuthentication(
            new SignedInUser(
                null,
                UUID.fromString(jwt.getClaimAsString("tid")),
                branch,
                device,
                List.of(),
                0,
                jwt.getId(),
                false),
            jwt);
      }
      user =
          new SignedInUser(
              UUID.fromString(jwt.getSubject()),
              UUID.fromString(jwt.getClaimAsString("tid")),
              optionalId(jwt, "bid"),
              optionalId(jwt, "did"),
              jwt.getClaimAsStringList("roles") == null
                  ? List.of()
                  : jwt.getClaimAsStringList("roles").stream().map(UUID::fromString).toList(),
              ((Number) jwt.getClaims().get("ver")).intValue(),
              jwt.getId(),
              AccessTokens.TWO_STEP_SETUP_SCOPE.equals(
                  jwt.getClaimAsString(AccessTokens.SCOPE_CLAIM)),
              optionalId(jwt, "sid"));
    } catch (RuntimeException malformed) {
      throw new InvalidBearerTokenException("The access token's claims are not as issued");
    }
    return new SignedInAuthentication(user, jwt);
  }

  private static UUID optionalId(Jwt jwt, String claim) {
    String value = jwt.getClaimAsString(claim);
    return value == null ? null : UUID.fromString(value);
  }

  /** A request made with a valid access token: the principal is the {@link SignedInUser}. */
  static final class SignedInAuthentication extends AbstractAuthenticationToken {

    private static final long serialVersionUID = 1L;

    private final SignedInUser user;
    private final transient Jwt token;

    SignedInAuthentication(SignedInUser user, Jwt token) {
      super(AuthorityUtils.createAuthorityList("USER"));
      this.user = user;
      this.token = token;
      setAuthenticated(true);
    }

    @Override
    public SignedInUser getPrincipal() {
      return user;
    }

    @Override
    public Jwt getCredentials() {
      return token;
    }

    @Override
    public String getName() {
      // A register's own token has no person: it is named by its device (DEVC-04).
      return user.deviceOnly() ? "device:" + user.deviceId() : user.userId().toString();
    }

    @Override
    public boolean equals(Object other) {
      return other instanceof SignedInAuthentication that
          && user.equals(that.user)
          && super.equals(other);
    }

    @Override
    public int hashCode() {
      return 31 * super.hashCode() + user.hashCode();
    }
  }
}
