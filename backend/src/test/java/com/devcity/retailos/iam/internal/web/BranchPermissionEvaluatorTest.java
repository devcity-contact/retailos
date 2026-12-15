package com.devcity.retailos.iam.internal.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.devcity.retailos.iam.BranchScope;
import com.devcity.retailos.iam.IamApi;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** AUTZ-04: where a permission is needed, and what a refusal records. */
class BranchPermissionEvaluatorTest {

  final IamApi access = mock(IamApi.class);
  final BranchPermissionEvaluator evaluator = new BranchPermissionEvaluator(access);
  final UUID nimal = UUID.randomUUID();
  final UUID colombo = UUID.randomUUID();
  final UUID kandy = UUID.randomUUID();
  final MockHttpServletRequest request = new MockHttpServletRequest();

  final ApiSecurityConfiguration.SignedInAuthentication signedIn =
      new ApiSecurityConfiguration.SignedInAuthentication(
          new SignedInUser(nimal, UUID.randomUUID(), null, null, List.of(), 0, "jti", false),
          Jwt.withTokenValue("t").header("alg", "ES256").subject(nimal.toString()).build());

  @BeforeEach
  void aRequest() {
    RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
  }

  @AfterEach
  void noRequest() {
    RequestContextHolder.resetRequestAttributes();
  }

  boolean has(Object where, String permission) {
    return evaluator.hasPermission(signedIn, where, permission);
  }

  @Test
  void aBranchNeedsThePermissionThere() {
    when(access.branchScope(nimal, "sale.discount.override"))
        .thenReturn(new BranchScope(false, Set.of(colombo)));

    assertThat(has(colombo, "sale.discount.override")).isTrue();
    assertThat(has(colombo.toString(), "sale.discount.override")).isTrue();
    assertThat(has(kandy, "sale.discount.override")).isFalse();
    assertThat(request.getAttribute(BranchPermissionEvaluator.REFUSED))
        .isEqualTo("sale.discount.override");
  }

  @Test
  void everyBranchOrNoBranchNeedsItEverywhere() {
    when(access.branchScope(nimal, "user.manage"))
        .thenReturn(new BranchScope(false, Set.of(colombo)));
    when(access.branchScope(nimal, "tenant.settings")).thenReturn(BranchScope.ALL);

    assertThat(has("*", "user.manage")).isFalse();
    assertThat(has(null, "user.manage")).isFalse();
    assertThat(has("*", "tenant.settings")).isTrue();
    assertThat(has(null, "tenant.settings")).isTrue();
  }

  @Test
  void anyBranchNeedsItSomewhere() {
    when(access.branchScope(nimal, "report.view"))
        .thenReturn(new BranchScope(false, Set.of(kandy)));
    when(access.branchScope(nimal, "audit.view")).thenReturn(BranchScope.NONE);

    assertThat(has("any", "report.view")).isTrue();
    assertThat(has("any", "audit.view")).isFalse();
  }

  @Test
  void anUnknownPermissionIsAMistakeInTheCode() {
    assertThatThrownBy(() -> has("*", "sale.fly")).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void someoneNotSignedInHasNothing() {
    assertThat(evaluator.hasPermission(null, "*", "audit.view")).isFalse();
    assertThat(request.getAttribute(BranchPermissionEvaluator.REFUSED)).isEqualTo("audit.view");
  }
}
