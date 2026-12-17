package com.devcity.retailos.devices;

import com.devcity.retailos.platform.error.ErrorCode;
import org.springframework.http.HttpStatus;

/** The Devices module's error codes (../Doc/modules.html#errors). */
public enum DevicesError implements ErrorCode {

  /**
   * An enrollment code that no register has, or that was used or expired (DEVC-03). The answer
   * never says which.
   */
  ENROLLMENT_CODE_INVALID("DEV-001", HttpStatus.BAD_REQUEST),

  /**
   * The register's device is locked or retired, or the register was deactivated (DEVC-04): it can
   * get no token and make no request until a manager enrolls it again or unlocks it.
   */
  DEVICE_NOT_ACTIVE("DEV-002", HttpStatus.FORBIDDEN),

  /**
   * Unlocking a device that was retired (DEVC-06): a retired device stays retired, so the register
   * is enrolled again instead.
   */
  DEVICE_RETIRED("DEV-003", HttpStatus.CONFLICT),

  /**
   * The register's app is older than this server supports (DEVC-05): it must update before it pulls
   * or signs anyone in. It can still get its token and push its sales, so none is stranded.
   */
  APP_TOO_OLD("DEV-004", HttpStatus.UPGRADE_REQUIRED);

  private final String code;
  private final HttpStatus status;

  DevicesError(String code, HttpStatus status) {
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
