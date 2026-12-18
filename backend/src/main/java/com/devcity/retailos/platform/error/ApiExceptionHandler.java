package com.devcity.retailos.platform.error;

import com.devcity.retailos.platform.web.RequestIds;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.filter.ServerHttpObservationFilter;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

/**
 * Turns every exception a controller lets out into Problem Details (CORE-04):
 *
 * <ul>
 *   <li>{@link DomainException}: its own code, status and detail.
 *   <li>A broken constraint, an unreadable body or a parameter of the wrong type: {@code VAL-001}
 *       with a field error for each (CORE-05).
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
  private final ObservationRegistry observations;

  public ApiExceptionHandler(
      ProblemWriter problems, ObjectProvider<ObservationRegistry> observations) {
    this.problems = problems;
    this.observations = observations.getIfAvailable(() -> ObservationRegistry.NOOP);
  }

  @ExceptionHandler(DomainException.class)
  public ResponseEntity<ProblemDetail> refused(DomainException e, HttpServletRequest request) {
    return problems.response(request, e.error(), e.args());
  }

  /** Over a limit: {@code 429 REQ-008} with {@code Retry-After} (AUTN-06, AUTN-07). */
  @ExceptionHandler(TooManyRequestsException.class)
  public ResponseEntity<ProblemDetail> tooMany(
      TooManyRequestsException e, HttpServletRequest request) {
    ResponseEntity<ProblemDetail> problem = problems.response(request, e.error());
    return ResponseEntity.status(problem.getStatusCode())
        .headers(problem.getHeaders())
        .header("Retry-After", Long.toString(e.retryAfterSeconds()))
        .body(problem.getBody());
  }

  /** Code found a value it refuses, e.g. a sort field the endpoint doesn't offer (CORE-06). */
  @ExceptionHandler(InvalidRequestException.class)
  public ResponseEntity<ProblemDetail> invalidRequest(
      InvalidRequestException e, HttpServletRequest request) {
    log.debug("Request {} refused: invalid values", RequestIds.of(request));
    return problems.invalid(request, e.fields());
  }

  /** {@code @Valid @RequestBody} found broken constraints: one field error each (CORE-05). */
  @ExceptionHandler(MethodArgumentNotValidException.class)
  public ResponseEntity<ProblemDetail> invalidBody(
      MethodArgumentNotValidException e, HttpServletRequest request) {
    log.debug("Request {} refused: invalid body", RequestIds.of(request));
    return problems.invalid(request, InvalidFields.of(e.getBindingResult()));
  }

  /** Constraints on a controller's parameters, e.g. {@code @RequestParam @Max(200) int limit}. */
  @ExceptionHandler(HandlerMethodValidationException.class)
  public ResponseEntity<ProblemDetail> invalidParameters(
      HandlerMethodValidationException e, HttpServletRequest request) {
    log.debug("Request {} refused: invalid parameters", RequestIds.of(request));
    return problems.invalid(request, InvalidFields.of(e));
  }

  /**
   * A body Jackson can't read. The field error names the path of the bad value; the message Jackson
   * writes quotes that value, so only the exception's type is logged.
   */
  @ExceptionHandler(HttpMessageNotReadableException.class)
  public ResponseEntity<ProblemDetail> unreadable(
      HttpMessageNotReadableException e, HttpServletRequest request) {
    log.debug("Request {} refused: {}", RequestIds.of(request), e.getClass().getSimpleName());
    return problems.invalid(request, InvalidFields.of(e));
  }

  /** A required query parameter or header is missing. */
  @ExceptionHandler({
    MissingServletRequestParameterException.class,
    MissingRequestHeaderException.class
  })
  public ResponseEntity<ProblemDetail> missing(Exception e, HttpServletRequest request) {
    log.debug("Request {} refused: {}", RequestIds.of(request), e.getClass().getSimpleName());
    String name =
        e instanceof MissingServletRequestParameterException parameter
            ? parameter.getParameterName()
            : ((MissingRequestHeaderException) e).getHeaderName();
    if (HttpHeaders.IF_MATCH.equalsIgnoreCase(name)) {
      return problems.response(request, CommonError.VERSION_REQUIRED);
    }
    return problems.invalid(request, List.of(InvalidField.of(name, InvalidField.REQUIRED)));
  }

  /**
   * The row changed between the version check and the write: a conditional update found no row, or
   * JPA's {@code @Version} check failed at commit (CORE-07).
   */
  @ExceptionHandler(OptimisticLockingFailureException.class)
  public ResponseEntity<ProblemDetail> changedMeanwhile(
      OptimisticLockingFailureException e, HttpServletRequest request) {
    log.debug("Request {} refused: changed meanwhile", RequestIds.of(request));
    return problems.response(request, CommonError.CHANGED);
  }

  /** A parameter that isn't the right type, e.g. {@code ?limit=ten}. */
  @ExceptionHandler(TypeMismatchException.class)
  public ResponseEntity<ProblemDetail> mismatch(
      TypeMismatchException e, HttpServletRequest request) {
    log.debug("Request {} refused: {}", RequestIds.of(request), e.getClass().getSimpleName());
    String name = e.getPropertyName() == null ? "" : e.getPropertyName();
    return problems.invalid(request, List.of(InvalidField.of(name, InvalidField.INVALID)));
  }

  @ExceptionHandler(Exception.class)
  public ResponseEntity<ProblemDetail> failed(Exception e, HttpServletRequest request) {
    if (e instanceof ErrorResponse refusal) {
      CommonError error = CommonError.forStatus(refusal.getStatusCode().value());
      if (error.status().is5xxServerError()) {
        log.error("Request {} failed", RequestIds.of(request), e);
        onTheSpan(request, e);
      } else {
        log.debug("Request {} refused: {}", RequestIds.of(request), e.getClass().getSimpleName());
      }
      return ResponseEntity.status(error.status())
          .headers(refusal.getHeaders())
          .contentType(MediaType.APPLICATION_PROBLEM_JSON)
          .body(problems.problem(request, error));
    }
    log.error("Request {} failed", RequestIds.of(request), e);
    onTheSpan(request, e);
    return problems.response(request, CommonError.UNEXPECTED);
  }

  /**
   * A failure handled here would leave the request's span looking fine: the error goes on it
   * (OBS-02), cleaned like the rest of the span before it leaves (platform.tracing.PrivateSpans).
   */
  private void onTheSpan(HttpServletRequest request, Exception e) {
    Observation current = observations.getCurrentObservation();
    ServerHttpObservationFilter.findObservationContext(request)
        .filter(context -> current != null && current.getContext() == context)
        .ifPresent(context -> current.error(e));
  }
}
