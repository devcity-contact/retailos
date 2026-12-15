package com.devcity.retailos.iam.internal.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Component;

/**
 * Recovery codes for two-step sign-in (AUTN-08): ten one-time codes, shown once when two-step
 * sign-in is turned on, for when the phone is lost. Each is ten characters from an alphabet without
 * look-alikes (no 0/o, 1/l/i), written {@code abcde-fghjk}: 50 random bits, so a plain SHA-256 is a
 * safe way to store it. Typed in any case, with or without the hyphen or spaces.
 */
@Component
public class RecoveryCodes {

  static final int COUNT = 10;
  private static final char[] ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789".toCharArray();

  private final SecureRandom random = new SecureRandom();

  /** New codes, to show the person once. */
  public List<String> generate() {
    List<String> codes = new ArrayList<>(COUNT);
    for (int i = 0; i < COUNT; i++) {
      StringBuilder code = new StringBuilder(11);
      for (int c = 0; c < 10; c++) {
        if (c == 5) {
          code.append('-');
        }
        code.append(ALPHABET[random.nextInt(ALPHABET.length)]);
      }
      codes.add(code.toString());
    }
    return codes;
  }

  /** What is stored for a code: SHA-256 of its normalised form, in hex. */
  public String hash(String code) {
    String normal = code.toLowerCase(Locale.ROOT).replaceAll("[\\s-]", "");
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(normal.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 isn't available", e);
    }
  }
}
