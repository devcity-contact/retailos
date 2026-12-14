package com.devcity.retailos.iam.internal.service;

import com.devcity.retailos.platform.error.ErrorCode;
import com.devcity.retailos.tenancy.TenancyApi;
import com.devcity.retailos.tenancy.TenancyError;
import com.devcity.retailos.tenancy.TenantStatus;
import org.springframework.stereotype.Service;

/**
 * Whether the signed-in caller of the current request may go on (../Doc/security.html#filters,
 * filter 10). For now the shop's account (TNT-04); the device, app version and lock checks join it
 * with the DEVC tasks.
 */
@Service
public class ClientCheckService {

  /** What the check found. */
  public enum Outcome {
    /** The caller may go on. */
    ALLOWED(null),
    /** The token's shop doesn't exist: the token isn't valid for anything. */
    NO_SUCH_SHOP(null),
    /** The shop is suspended by DevCity support. */
    SHOP_SUSPENDED(TenancyError.TENANT_SUSPENDED);

    private final ErrorCode error;

    Outcome(ErrorCode error) {
      this.error = error;
    }

    /** The error the request is refused with, when it is another module's ({@code TEN-001}). */
    public ErrorCode error() {
      return error;
    }
  }

  private final TenancyApi tenancy;

  public ClientCheckService(TenancyApi tenancy) {
    this.tenancy = tenancy;
  }

  /** Checks the shop of the current request context, under row-level security. */
  public Outcome check() {
    return tenancy
        .status()
        .map(status -> status == TenantStatus.SUSPENDED ? Outcome.SHOP_SUSPENDED : Outcome.ALLOWED)
        .orElse(Outcome.NO_SUCH_SHOP);
  }
}
