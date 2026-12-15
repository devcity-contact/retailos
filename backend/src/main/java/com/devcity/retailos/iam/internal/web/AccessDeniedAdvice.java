package com.devcity.retailos.iam.internal.web;

import com.devcity.retailos.iam.IamError;
import com.devcity.retailos.platform.error.ProblemWriter;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Objects;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * A refused {@code @PreAuthorize} (AUTZ-04): {@code 403 AUTH-003}, its detail naming the permission
 * the person lacks. Before the platform's handlers, whose catch-all would answer 500.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
class AccessDeniedAdvice {

  private final ProblemWriter problems;

  AccessDeniedAdvice(ProblemWriter problems) {
    this.problems = problems;
  }

  @ExceptionHandler(AccessDeniedException.class)
  ResponseEntity<ProblemDetail> denied(AccessDeniedException e, HttpServletRequest request) {
    Object permission = request.getAttribute(BranchPermissionEvaluator.REFUSED);
    return problems.response(
        request, IamError.PERMISSION_DENIED, Objects.toString(permission, "—"));
  }
}
