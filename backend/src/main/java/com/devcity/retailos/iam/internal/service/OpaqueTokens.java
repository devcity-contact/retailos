package com.devcity.retailos.iam.internal.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

/**
 * Opaque tokens handed to a person and kept only as a hash: refresh tokens (AUTN-09) and one-time
 * e-mail links (AUTN-14, AUTN-15). A token is the shop's id, a dot, and 256 random bits in
 * base64url: the shop's id lets it be looked up under row-level security before anything else is
 * known; the database keeps only its SHA-256.
 */
final class OpaqueTokens {

  private static final SecureRandom RANDOM = new SecureRandom();

  private OpaqueTokens() {}

  /** A new token for the shop. */
  static String newToken(UUID tenantId) {
    byte[] secret = new byte[32];
    RANDOM.nextBytes(secret);
    return tenantId + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
  }

  /** The shop's id at the front of a token, or {@code null} for anything else. */
  static UUID tenantOf(String token) {
    if (token == null || token.length() > 200) {
      return null;
    }
    int dot = token.indexOf('.');
    if (dot != 36 || token.length() < 40) {
      return null;
    }
    try {
      return UUID.fromString(token.substring(0, dot));
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  /** What is stored for a token: its SHA-256, in hex. */
  static String hash(String token) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 isn't available", e);
    }
  }
}
