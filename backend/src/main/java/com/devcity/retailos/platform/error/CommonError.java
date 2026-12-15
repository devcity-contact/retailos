package com.devcity.retailos.platform.error;

import org.springframework.http.HttpStatus;

/**
 * Errors that don't belong to one module: a request the server can't read or route, and failures of
 * the server itself (CORE-04).
 */
public enum CommonError implements ErrorCode {

  /** The body, a parameter or a header is missing or wrong. CORE-05 adds the field list. */
  VALIDATION_FAILED("VAL-001", HttpStatus.BAD_REQUEST),
  NOT_FOUND("REQ-001", HttpStatus.NOT_FOUND),
  METHOD_NOT_ALLOWED("REQ-002", HttpStatus.METHOD_NOT_ALLOWED),
  NOT_ACCEPTABLE("REQ-003", HttpStatus.NOT_ACCEPTABLE),
  TOO_LARGE("REQ-004", HttpStatus.CONTENT_TOO_LARGE),
  UNSUPPORTED_MEDIA_TYPE("REQ-005", HttpStatus.UNSUPPORTED_MEDIA_TYPE),
  /** Someone else changed it since the client read it: its {@code If-Match} is stale (CORE-07). */
  CHANGED("REQ-006", HttpStatus.PRECONDITION_FAILED),
  /** A {@code PUT} or {@code PATCH} without {@code If-Match} (CORE-07). */
  VERSION_REQUIRED("REQ-007", HttpStatus.PRECONDITION_REQUIRED),
  /**
   * Over a rate limit (AUTN-06, api.html#rate-limits); {@code Retry-After} says when to try again.
   */
  TOO_MANY_REQUESTS("REQ-008", HttpStatus.TOO_MANY_REQUESTS),
  /** A bug or an outage: the details are only in the log, found by the request id. */
  UNEXPECTED("SYS-001", HttpStatus.INTERNAL_SERVER_ERROR),
  UNAVAILABLE("SYS-002", HttpStatus.SERVICE_UNAVAILABLE);

  private final String code;
  private final HttpStatus status;

  CommonError(String code, HttpStatus status) {
    this.code = code;
    this.status = status;
  }

  @Override
  public String code() {
    return code;
  }

  @Override
  public HttpStatus status() {
    return status;
  }

  /**
   * The code for an HTTP status that Spring or the servlet container chose, e.g. 405 for a POST to
   * a GET-only endpoint. A status without its own code is reported as {@link #UNEXPECTED}.
   */
  public static CommonError forStatus(int status) {
    for (CommonError error : values()) {
      if (error.status.value() == status) {
        return error;
      }
    }
    return UNEXPECTED;
  }
}
