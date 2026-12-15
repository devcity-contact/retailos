package com.devcity.retailos.iam.internal.model;

import java.util.UUID;

/**
 * The account an e-mail signs in to (AUTN-07), found before any shop is known: just what checking
 * the password needs.
 *
 * @param tenantId the account's shop
 * @param userId the person
 * @param passwordHash the Argon2id hash, or {@code null} for someone who signs in only with a PIN
 * @param twoStep whether the account uses two-step sign-in (AUTN-08)
 */
public record SignInAccount(UUID tenantId, UUID userId, String passwordHash, boolean twoStep) {

  @Override
  public String toString() {
    // Never the hash, in a log line or an exception.
    return "SignInAccount[tenantId=" + tenantId + ", userId=" + userId + "]";
  }
}
