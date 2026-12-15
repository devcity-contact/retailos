package com.devcity.retailos.platform.error.internal.web;

import com.devcity.retailos.platform.error.CommonError;
import com.devcity.retailos.platform.error.ProblemWriter;
import com.devcity.retailos.platform.web.RequestIds;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The error page for failures outside Spring MVC (CORE-04), such as an exception in a servlet
 * filter: the servlet container forwards those to {@code /error}. It replaces Spring Boot's own
 * error page, whose JSON has another shape, so every error is Problem Details.
 */
@RestController
public class ErrorPageController implements ErrorController {

  private static final Logger log = LoggerFactory.getLogger(ErrorPageController.class);

  private final ProblemWriter problems;

  public ErrorPageController(ProblemWriter problems) {
    this.problems = problems;
  }

  @RequestMapping("${server.error.path:/error}")
  @PreAuthorize("permitAll()")
  public ResponseEntity<ProblemDetail> error(HttpServletRequest request) {
    if (!(request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE) instanceof Integer status)) {
      // Called directly, not forwarded by the container: there is nothing at /error.
      return problems.response(request, CommonError.NOT_FOUND);
    }
    CommonError error = CommonError.forStatus(status);
    Object exception = request.getAttribute(RequestDispatcher.ERROR_EXCEPTION);
    if (exception instanceof Throwable cause) {
      log.error("Request {} failed outside the controllers", RequestIds.of(request), cause);
    } else if (error.status().is5xxServerError()) {
      log.error("Request {} failed with status {}", RequestIds.of(request), status);
    }
    return problems.response(request, error);
  }
}
