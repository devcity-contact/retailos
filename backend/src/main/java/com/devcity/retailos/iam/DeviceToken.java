package com.devcity.retailos.iam;

import java.time.Instant;

/**
 * A register's own access token (DEVC-04): its shop, branch and device, and no person. Accepted
 * only where a register works alone: PIN sign-in and sync.
 *
 * @param value the signed JWT, for the {@code Authorization: Bearer} header
 * @param expiresAt when it stops working: 10 minutes after it was issued
 */
public record DeviceToken(String value, Instant expiresAt) {

  @Override
  public String toString() {
    return "DeviceToken[***, expiresAt=" + expiresAt + "]";
  }
}
