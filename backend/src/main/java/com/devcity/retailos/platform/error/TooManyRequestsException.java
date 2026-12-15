package com.devcity.retailos.platform.error;

/**
 * Over a limit, such as an account locked after failed sign-ins (AUTN-07): {@code 429 REQ-008} with
 * {@code Retry-After} in seconds (api.html#rate-limits).
 */
public class TooManyRequestsException extends DomainException {

  private static final long serialVersionUID = 1L;

  private final long retryAfterSeconds;

  public TooManyRequestsException(long retryAfterSeconds) {
    super(CommonError.TOO_MANY_REQUESTS);
    this.retryAfterSeconds = Math.max(1, retryAfterSeconds);
  }

  /** When to try again, in whole seconds; at least 1. */
  public long retryAfterSeconds() {
    return retryAfterSeconds;
  }
}
