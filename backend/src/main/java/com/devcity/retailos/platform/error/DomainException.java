package com.devcity.retailos.platform.error;

import java.util.Arrays;
import java.util.Objects;

/**
 * A business rule refused the request (CORE-04): {@code throw new
 * DomainException(SalesError.RETURN_TOO_HIGH, sku)}. It becomes a Problem Details response with the
 * error's code and status, its text in the caller's language, and the arguments filled into the
 * detail.
 *
 * <p>The exception message is only the code, so a log line never carries the arguments: they can
 * hold personal data. Never put a secret, token or another tenant's id in the arguments.
 */
public class DomainException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  private final transient ErrorCode error;
  private final transient Object[] args;

  public DomainException(ErrorCode error, Object... args) {
    super(Objects.requireNonNull(error, "error").code(), null, false, false);
    this.error = error;
    this.args = args.clone();
  }

  public ErrorCode error() {
    return error;
  }

  /** Values for the detail's {@code {0}}, {@code {1}}… placeholders. */
  public Object[] args() {
    return Arrays.copyOf(args, args.length);
  }
}
