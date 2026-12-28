package com.devcity.retailos.iam.internal.web;

import java.io.Serializable;
import java.util.List;
import java.util.UUID;

/**
 * Who a checked access token says is calling (AUTN-05): its claims, read once (AUTN-04). The
 * request's principal; the context filter (TNT-01) puts the shop, user and branch from it into the
 * request context for row-level security and logs.
 *
 * @param userId {@code sub}
 * @param tenantId {@code tid}
 * @param branchId {@code bid}, or null
 * @param deviceId {@code did}, or null
 * @param roleIds {@code roles}
 * @param tokenVersion {@code ver}, checked against the user's current version by AUTN-12
 * @param tokenId {@code jti}, for logs and audit
 * @param twoStepSetupOnly the token only sets up two-step sign-in ({@code scp}, AUTN-08); every
 *     other request is refused
 * @param sessionId {@code sid}: the refresh-token family of the sign-in (ADMA-11), or null
 */
public record SignedInUser(
    UUID userId,
    UUID tenantId,
    UUID branchId,
    UUID deviceId,
    List<UUID> roleIds,
    int tokenVersion,
    String tokenId,
    boolean twoStepSetupOnly,
    UUID sessionId)
    implements Serializable {

  public SignedInUser {
    roleIds = List.copyOf(roleIds);
  }

  /** A token not tied to a sign-in's refresh tokens: a register's, or one only for setup. */
  public SignedInUser(
      UUID userId,
      UUID tenantId,
      UUID branchId,
      UUID deviceId,
      List<UUID> roleIds,
      int tokenVersion,
      String tokenId,
      boolean twoStepSetupOnly) {
    this(
        userId,
        tenantId,
        branchId,
        deviceId,
        roleIds,
        tokenVersion,
        tokenId,
        twoStepSetupOnly,
        null);
  }

  /**
   * A register's own token, with no one signed in (DEVC-04): only {@code tid}, {@code bid} and
   * {@code did}.
   */
  public boolean deviceOnly() {
    return userId == null;
  }
}
