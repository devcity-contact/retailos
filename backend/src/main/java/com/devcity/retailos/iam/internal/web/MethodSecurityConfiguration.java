package com.devcity.retailos.iam.internal.web;

import com.devcity.retailos.iam.IamApi;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.security.access.expression.method.DefaultMethodSecurityExpressionHandler;
import org.springframework.security.access.expression.method.MethodSecurityExpressionHandler;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;

/**
 * Method security (AUTZ-04, ../Doc/security.html#rbac): every endpoint says who may call it with
 * {@code @PreAuthorize}, checked on the server for every request.
 *
 * <ul>
 *   <li>{@code hasPermission(#branchId, 'sale.discount.override')}, {@code hasPermission('*',
 *       'tenant.settings')} or {@code hasPermission('any', 'report.view')}: see {@link
 *       BranchPermissionEvaluator};
 *   <li>{@code isAuthenticated()}: anyone signed in, such as for their own account;
 *   <li>{@code permitAll()}: sign-in and the other requests that hand tokens out.
 * </ul>
 *
 * <p>The architecture rules {@code endpoints-declare-access} and {@code known-permissions} check
 * that every endpoint has one, with permissions from the catalog. A refusal is {@code 403 AUTH-003}
 * naming the permission ({@link AccessDeniedAdvice}).
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@EnableMethodSecurity
class MethodSecurityConfiguration {

  @Bean
  static MethodSecurityExpressionHandler methodSecurityExpressionHandler(@Lazy IamApi access) {
    DefaultMethodSecurityExpressionHandler handler = new DefaultMethodSecurityExpressionHandler();
    handler.setPermissionEvaluator(new BranchPermissionEvaluator(access));
    return handler;
  }
}
