package com.devcity.retailos.iam.internal.web;

import com.devcity.retailos.platform.error.ErrorCode;
import org.springframework.http.HttpStatus;

/** The identity module's error codes (../Doc/modules.html#errors). */
enum IamError implements ErrorCode {

  /** No access token, or one that is expired, changed, unknown or not ours (AUTN-05). */
  SIGN_IN_REQUIRED("AUTH-001", HttpStatus.UNAUTHORIZED);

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
