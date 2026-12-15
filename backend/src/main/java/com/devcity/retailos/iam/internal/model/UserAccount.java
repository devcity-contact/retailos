package com.devcity.retailos.iam.internal.model;

import java.util.UUID;

/**
 * A person of the shop, as the users API shows them (AUTZ-07, dd:app_user).
 *
 * @param email for signing in to the back office; {@code null} for someone with only a PIN
 * @param invited they have an e-mail address but haven't set their first password yet
 * @param version the row's version, the ETag a change sends back as If-Match
 */
public record UserAccount(
    UUID id,
    String fullName,
    String email,
    boolean active,
    boolean invited,
    boolean mfaEnabled,
    long version) {

  /** Where the person stands: turned off, still to accept their invitation, or able to work. */
  public enum Status {
    INVITED,
    ACTIVE,
    DEACTIVATED
  }

  public Status status() {
    if (!active) {
      return Status.DEACTIVATED;
    }
    return invited ? Status.INVITED : Status.ACTIVE;
  }
}
