package com.devcity.retailos.tenancy;

import com.devcity.retailos.platform.error.ErrorCode;
import org.springframework.http.HttpStatus;

/** The Tenancy module's error codes (../Doc/modules.html#errors). */
public enum TenancyError implements ErrorCode {

  /** The shop is suspended by DevCity support; none of its users can do anything (TNT-04). */
  TENANT_SUSPENDED("TEN-001", HttpStatus.FORBIDDEN);

  private final String code;
  private final HttpStatus status;

  TenancyError(String code, HttpStatus status) {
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
