package com.devcity.retailos.platform.error;

import com.devcity.retailos.platform.web.RequestIds;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Turns every exception a controller lets out into Problem Details (CORE-04):
 *
 * <ul>
 *   <li>{@link DomainException}: its own code, status and detail.
 *   <li>An unreadable body or a parameter of the wrong type: {@code VAL-001}.
 *   <li>A request Spring refuses (unknown path, wrong method or content type): the code for its
 *       status, with Spring's headers such as {@code Allow}.
 *   <li>Anything else is a bug: {@code SYS-001}, logged with the request id. The client sees no
 *       exception text.
 * </ul>
 */
@RestControllerAdvice
public class ApiExceptionHandler {

  private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

  private final ProblemWriter problems;

  public ApiExceptionHandler(ProblemWriter problems) {
    this.problems = problems;
  }

  @ExceptionHandler(DomainException.class)
  public ResponseEntity<ProblemDetail> refused(DomainException e, HttpServletRequest request) {
    return problems.response(request, e.error(), e.args());
  }

  /** Jackson's message quotes the bad value, so only its type is logged. */
  @ExceptionHandler({HttpMessageNotReadableException.class, TypeMismatchException.class})
  public ResponseEntity<ProblemDetail> unreadable(Exception e, HttpServletRequest request) {
    log.debug("Request {} refused: {}", RequestIds.of(request), e.getClass().getSimpleName());
    return problems.response(request, CommonError.VALIDATION_FAILED);
  }

  @ExceptionHandler(Exception.class)
  public ResponseEntity<ProblemDetail> failed(Exception e, HttpServletRequest request) {
    if (e instanceof ErrorResponse refusal) {
      CommonError error = CommonError.forStatus(refusal.getStatusCode().value());
      if (error.status().is5xxServerError()) {
        log.error("Request {} failed", RequestIds.of(request), e);
      } else {
        log.debug("Request {} refused: {}", RequestIds.of(request), e.getClass().getSimpleName());
      }
      return ResponseEntity.status(error.status())
          .headers(refusal.getHeaders())
          .contentType(MediaType.APPLICATION_PROBLEM_JSON)
          .body(problems.problem(request, error));
    }
    log.error("Request {} failed", RequestIds.of(request), e);
    return problems.response(request, CommonError.UNEXPECTED);
  }
}
