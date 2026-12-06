package com.devcity.retailos.platform.error;

import com.devcity.retailos.platform.i18n.Messages;
import com.devcity.retailos.platform.web.RequestIds;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.LocaleResolver;
import tools.jackson.databind.json.JsonMapper;

/**
 * Builds every error response (CORE-04): RFC 9457 Problem Details with the stable {@code code}, the
 * request id, and the title and detail in the caller's language (../Doc/api.html#errors).
 *
 * <pre>
 * { "type": "urn:retailos:error:AUTH-003", "title": "Permission denied", "status": 403,
 *   "detail": "Missing permission: refund.create", "instance": "/api/v1/returns",
 *   "code": "AUTH-003", "requestId": "0193…" }
 * </pre>
 *
 * <p>Controllers get it through {@link ApiExceptionHandler}; our servlet filters, which run before
 * Spring MVC, call {@link #write} so their errors look the same. The body never holds an exception
 * message, a stack trace or SQL: only text from the message bundles.
 */
@Component
public class ProblemWriter {

  private static final String TYPE_PREFIX = "urn:retailos:error:";

  private final Messages messages;
  private final LocaleResolver languages;
  private final JsonMapper json;

  public ProblemWriter(Messages messages, LocaleResolver languages, JsonMapper json) {
    this.messages = messages;
    this.languages = languages;
    this.json = json;
  }

  /** The Problem Details for {@code error}, with {@code args} filled into its detail. */
  public ProblemDetail problem(HttpServletRequest request, ErrorCode error, Object... args) {
    Locale language = languages.resolveLocale(request);
    ProblemDetail problem = ProblemDetail.forStatus(error.status());
    problem.setType(URI.create(TYPE_PREFIX + error.code()));
    problem.setTitle(messages.get(language, "error." + error.code() + ".title"));
    messages
        .find(language, "error." + error.code() + ".detail", args)
        .ifPresent(problem::setDetail);
    URI instance = instanceOf(request);
    if (instance != null) {
      problem.setInstance(instance);
    }
    problem.setProperty("code", error.code());
    if (error == CommonError.VALIDATION_FAILED) {
      problem.setProperty("errors", List.of());
    }
    String requestId = RequestIds.of(request);
    if (requestId != null) {
      problem.setProperty("requestId", requestId);
    }
    return problem;
  }

  /** The same, as a response for a controller or exception handler. */
  public ResponseEntity<ProblemDetail> response(
      HttpServletRequest request, ErrorCode error, Object... args) {
    return ResponseEntity.status(error.status())
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .body(problem(request, error, args));
  }

  /**
   * A {@code VAL-001} response listing what is wrong with each field (CORE-05), each message in the
   * caller's language from {@code validation.<CODE>}.
   */
  public ResponseEntity<ProblemDetail> invalid(
      HttpServletRequest request, List<InvalidField> fields) {
    Locale language = languages.resolveLocale(request);
    ProblemDetail problem = problem(request, CommonError.VALIDATION_FAILED);
    problem.setProperty(
        "errors",
        fields.stream()
            .map(field ->
                new ShownField(
                    field.field(),
                    field.code(),
                    messages.get(language, "validation." + field.code(), field.args().toArray())))
            .toList());
    return ResponseEntity.status(CommonError.VALIDATION_FAILED.status())
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .body(problem);
  }

  /** One entry of {@code errors}, as clients read it (packages/api-client, fieldErrorSchema). */
  record ShownField(String field, String code, String message) {}

  /** Writes the response directly, for a servlet filter that stops the request. */
  public void write(
      HttpServletRequest request, HttpServletResponse response, ErrorCode error, Object... args)
      throws IOException {
    ProblemDetail problem = problem(request, error, args);
    response.setStatus(error.status().value());
    response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    response.setCharacterEncoding("UTF-8");
    json.writeValue(response.getOutputStream(), problem);
  }

  /** The path that failed, without the query string, which can hold personal data. */
  private static URI instanceOf(HttpServletRequest request) {
    Object original = request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI);
    String path = original instanceof String uri ? uri : request.getRequestURI();
    try {
      return path == null ? null : URI.create(path);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }
}
