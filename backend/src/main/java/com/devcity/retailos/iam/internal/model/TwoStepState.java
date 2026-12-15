package com.devcity.retailos.iam.internal.model;

import java.util.List;
import java.util.UUID;

/**
 * A person's two-step sign-in, as stored (AUTN-08).
 *
 * @param userId the person
 * @param email their e-mail, the account name an authenticator app shows
 * @param enabled two-step sign-in is on
 * @param encryptedSecret the TOTP secret as {@code TwoStepSecrets} stored it; {@code null} before
 *     setup starts
 * @param lastStep the last 30-second step whose code was accepted, or {@code null}
 * @param recoveryCodeHashes SHA-256 of each unused recovery code
 */
public record TwoStepState(
    UUID userId,
    String email,
    boolean enabled,
    byte[] encryptedSecret,
    Long lastStep,
    List<String> recoveryCodeHashes) {

  public TwoStepState {
    recoveryCodeHashes = List.copyOf(recoveryCodeHashes);
  }

  @Override
  public String toString() {
    // Never the secret or the hashes.
    return "TwoStepState[userId=" + userId + ", enabled=" + enabled + "]";
  }
}
