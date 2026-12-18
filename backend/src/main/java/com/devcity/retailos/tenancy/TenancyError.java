package com.devcity.retailos.tenancy;

import com.devcity.retailos.platform.error.ErrorCode;
import org.springframework.http.HttpStatus;

/** The Tenancy module's error codes (../Doc/modules.html#errors). */
public enum TenancyError implements ErrorCode {

  /** The shop is suspended by DevCity support; none of its users can do anything (TNT-04). */
  TENANT_SUSPENDED("TEN-001", HttpStatus.FORBIDDEN),

  /**
   * The shop is locked after its grace period (BIZ-07): read-only until it is paid, and its
   * registers can't open a new shift.
   */
  TENANT_LOCKED("TEN-002", HttpStatus.FORBIDDEN),

  /**
   * Not included in the shop's plan, or over one of its limits (BIZ-06). Its detail takes which, as
   * {@code 0} branches, {@code 1} registers, {@code 2} users or {@code 3} products, with the number
   * the plan allows; or a feature, as {@code 4} industry modules, {@code 5} custom roles and branch
   * managers, {@code 6} the audit log viewer, {@code 7} Windows registers or {@code 8} any other.
   */
  NOT_IN_PLAN("PLAN-001", HttpStatus.FORBIDDEN);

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
