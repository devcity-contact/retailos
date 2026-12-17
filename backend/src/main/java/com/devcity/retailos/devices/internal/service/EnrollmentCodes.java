package com.devcity.retailos.devices.internal.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Locale;

/**
 * One-time enrollment codes (DEVC-02, ../Doc/offline-sync.html#bootstrap): 12 characters of
 * Crockford's base32, about 60 bits, shown in groups of four ({@code K7QM-3XZP-9WTB}) for a manager
 * to type on a new register. A code lives 15 minutes and the enroll endpoint is rate limited
 * (DEVC-03), so that is plenty against guessing. Only its SHA-256 is kept.
 *
 * <p>Typed back, case, spaces and dashes don't matter, and the letters people mix up read as the
 * digits they look like: I and L as 1, O as 0 (Crockford). U is not in the alphabet.
 */
public final class EnrollmentCodes {

  /** Crockford's base32: digits and capitals without I, L, O and U. */
  static final String ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";

  static final int LENGTH = 12;

  private static final SecureRandom RANDOM = new SecureRandom();

  private EnrollmentCodes() {}

  /** A new code, in groups of four. */
  public static String newCode() {
    StringBuilder code = new StringBuilder();
    for (int i = 0; i < LENGTH; i++) {
      if (i > 0 && i % 4 == 0) {
        code.append('-');
      }
      code.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
    }
    return code.toString();
  }

  /**
   * A typed code as stored: capitals only, no spaces or dashes, I and L as 1, O as 0; {@code null}
   * if it can't be a code.
   */
  public static String normalized(String typed) {
    if (typed == null) {
      return null;
    }
    StringBuilder code = new StringBuilder();
    for (char c : typed.toUpperCase(Locale.ROOT).toCharArray()) {
      if (c == '-' || Character.isWhitespace(c)) {
        continue;
      }
      char read = c == 'I' || c == 'L' ? '1' : c == 'O' ? '0' : c;
      if (ALPHABET.indexOf(read) < 0) {
        return null;
      }
      code.append(read);
    }
    return code.length() == LENGTH ? code.toString() : null;
  }

  /** The hash kept for a code: SHA-256 of its normalized form, in hex. */
  public static String hash(String code) {
    String normalized = normalized(code);
    if (normalized == null) {
      throw new IllegalArgumentException("Not an enrollment code");
    }
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256")
                  .digest(normalized.getBytes(StandardCharsets.US_ASCII)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
