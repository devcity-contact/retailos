package com.devcity.retailos.iam;

import com.devcity.retailos.platform.error.ErrorCode;
import org.springframework.http.HttpStatus;

/** The identity module's error codes (../Doc/modules.html#errors). */
public enum IamError implements ErrorCode {

  /** No access token, or one that is expired, changed, unknown or not ours (AUTN-05). */
  SIGN_IN_REQUIRED("AUTH-001", HttpStatus.UNAUTHORIZED),

  /**
   * Sign-in with an e-mail or password that doesn't match (AUTN-07): the same answer for both, so
   * it doesn't tell which e-mails have an account.
   */
  WRONG_CREDENTIALS("AUTH-002", HttpStatus.UNAUTHORIZED),

  /**
   * The account uses two-step sign-in and the request has no valid code for it (AUTN-07, AUTN-08).
   */
  TWO_STEP_NEEDED("AUTH-004", HttpStatus.UNAUTHORIZED);

  private final String code;
  private final HttpStatus status;

  IamError(String code, HttpStatus status) {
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
}
