package com.devcity.retailos.iam.internal.service;

import com.devcity.retailos.platform.error.ErrorCode;
import com.devcity.retailos.tenancy.TenancyApi;
import com.devcity.retailos.tenancy.TenancyError;
import com.devcity.retailos.tenancy.TenantStatus;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Whether the signed-in caller of the current request may go on (../Doc/security.html#filters,
 * filter 10): the shop's account (TNT-04) and the token's version (AUTN-12); the device, app
 * version and lock checks join it with the DEVC tasks.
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
    SHOP_SUSPENDED(TenancyError.TENANT_SUSPENDED),
    /** The shop is locked after its grace period, and the request would change something. */
    SHOP_LOCKED(TenancyError.TENANT_LOCKED),
    /**
     * The token's version isn't the person's any more (AUTN-12): their roles or permissions
     * changed, or they were turned off. Like any token that isn't valid; the app refreshes.
     */
    STALE_TOKEN(null);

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
  private final TokenVersions tokenVersions;

  public ClientCheckService(TenancyApi tenancy, TokenVersions tokenVersions) {
    this.tenancy = tenancy;
    this.tokenVersions = tokenVersions;
  }

  /**
   * Checks the shop of the current request context, under row-level security, then the token's
   * version for the person (AUTN-12), then whether a locked shop may make the change (BIZ-07).
   *
   * @param changes whether the request would change something a locked shop may not: see {@code
   *     ClientCheckFilter}
   */
  public Outcome check(UUID tenantId, UUID userId, int tokenVersion, boolean changes) {
    TenantStatus status = tenancy.status().orElse(null);
    if (status == null) {
      return Outcome.NO_SUCH_SHOP;
    }
    if (status == TenantStatus.SUSPENDED) {
      return Outcome.SHOP_SUSPENDED;
    }
    // A register's own token has no person, so no person's version (DEVC-04).
    if (userId != null && !tokenVersions.isCurrent(tenantId, userId, tokenVersion)) {
      return Outcome.STALE_TOKEN;
    }
    return status == TenantStatus.LOCKED && changes ? Outcome.SHOP_LOCKED : Outcome.ALLOWED;
  }
}
