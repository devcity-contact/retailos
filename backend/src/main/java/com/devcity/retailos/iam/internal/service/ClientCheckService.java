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
   * version for the person (AUTN-12).
   */
  public Outcome check(UUID tenantId, UUID userId, int tokenVersion) {
    Outcome shop =
        tenancy
            .status()
            .map(status ->
                status == TenantStatus.SUSPENDED ? Outcome.SHOP_SUSPENDED : Outcome.ALLOWED)
            .orElse(Outcome.NO_SUCH_SHOP);
    if (shop != Outcome.ALLOWED) {
      return shop;
    }
    if (userId == null) {
      // A register's own token: no person, so no person's version (DEVC-04).
      return Outcome.ALLOWED;
    }
    return tokenVersions.isCurrent(tenantId, userId, tokenVersion)
        ? Outcome.ALLOWED
        : Outcome.STALE_TOKEN;
  }
}
