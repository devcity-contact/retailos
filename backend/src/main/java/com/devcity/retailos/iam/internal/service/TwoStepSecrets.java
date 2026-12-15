package com.devcity.retailos.iam.internal.service;

import com.devcity.retailos.platform.config.RetailOsProperties;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Encrypts each person's two-step secret for the database (AUTN-08): AES-256-GCM under {@code
 * MFA_ENCRYPTION_KEY}, with the user's id as associated data, so a copy of the database or a backup
 * alone can't make codes, and a value moved to another person's row doesn't decrypt. Stored as one
 * version byte (1), the 12-byte nonce, then the ciphertext and its tag.
 *
 * <p>The key is required in staging and production. On your computer and in tests a temporary key
 * is made at start-up, so two-step setups made there stop working when the application stops.
 */
@Component
public class TwoStepSecrets {

  static final String VARIABLE = "MFA_ENCRYPTION_KEY";
  static final String MAKE_ONE = "openssl rand -base64 32";
  private static final byte VERSION = 1;
  private static final int NONCE_BYTES = 12;
  private static final int TAG_BITS = 128;
  private static final Logger log = LoggerFactory.getLogger(TwoStepSecrets.class);

  private final SecretKeySpec key;
  private final SecureRandom random = new SecureRandom();

  public TwoStepSecrets(
      @Value("${retailos.security.two-step.encryption-key:}") String encodedKey,
      RetailOsProperties properties) {
    byte[] raw;
    if (encodedKey.isBlank()) {
      if (properties.environment().isShared()) {
        throw new IllegalStateException(VARIABLE + " is not set. Make a key with: " + MAKE_ONE);
      }
      raw = new byte[32];
      random.nextBytes(raw);
      log.warn(
          "No {} set: two-step secrets use a temporary key, so setups made now stop working when"
              + " the application stops. Fine on your computer and in tests only.",
          VARIABLE);
    } else {
      try {
        raw = Base64.getDecoder().decode(encodedKey.strip());
      } catch (IllegalArgumentException e) {
        throw new IllegalStateException(VARIABLE + " isn't base64. Make a key with: " + MAKE_ONE);
      }
      if (raw.length != 32) {
        throw new IllegalStateException(
            VARIABLE + " must be 32 bytes (256 bits). Make a key with: " + MAKE_ONE);
      }
    }
    this.key = new SecretKeySpec(raw, "AES");
  }

  /** The secret, encrypted for this person's row. */
  public byte[] encrypt(UUID userId, byte[] secret) {
    byte[] nonce = new byte[NONCE_BYTES];
    random.nextBytes(nonce);
    byte[] sealed = run(Cipher.ENCRYPT_MODE, nonce, userId, secret);
    return ByteBuffer.allocate(1 + NONCE_BYTES + sealed.length)
        .put(VERSION)
        .put(nonce)
        .put(sealed)
        .array();
  }

  /**
   * The secret back.
   *
   * @throws IllegalStateException the value wasn't made for this person, with this key
   */
  public byte[] decrypt(UUID userId, byte[] stored) {
    if (stored == null || stored.length <= 1 + NONCE_BYTES || stored[0] != VERSION) {
      throw new IllegalStateException("Not a two-step secret this application made");
    }
    byte[] nonce = java.util.Arrays.copyOfRange(stored, 1, 1 + NONCE_BYTES);
    byte[] sealed = java.util.Arrays.copyOfRange(stored, 1 + NONCE_BYTES, stored.length);
    return run(Cipher.DECRYPT_MODE, nonce, userId, sealed);
  }

  private byte[] run(int mode, byte[] nonce, UUID userId, byte[] input) {
    try {
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, nonce));
      cipher.updateAAD(userId.toString().getBytes(StandardCharsets.US_ASCII));
      return cipher.doFinal(input);
    } catch (GeneralSecurityException e) {
      // A wrong key, another person's value, or a changed one: never the value in the message.
      throw new IllegalStateException("Can't decrypt the two-step secret for user " + userId, e);
    }
  }
}
