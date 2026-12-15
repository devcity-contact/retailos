package com.devcity.retailos.iam.internal.service;

import com.devcity.retailos.platform.time.BusinessCalendar;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.OptionalLong;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * Time-based one-time codes for two-step sign-in (AUTN-08): RFC 6238 with HMAC-SHA1, 6 digits, a
 * new code every 30 seconds, as Google Authenticator, Microsoft Authenticator and similar apps make
 * them. Written here on the JDK instead of a library: it is short, and the one tech-stack.html
 * suggested has had no release since 2020. TotpTest checks it against the RFC's test vectors.
 *
 * <p>A code is accepted for the current step and one step either side, for a phone clock a little
 * off, and only for a step after the last one accepted, so a code can't be used twice.
 */
@Component
public class Totp {

  static final int DIGITS = 6;
  static final long PERIOD_SECONDS = 30;
  static final int SECRET_BYTES = 20;
  static final String ISSUER = "RetailOS";
  private static final char[] BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".toCharArray();

  private final BusinessCalendar calendar;
  private final SecureRandom random = new SecureRandom();

  public Totp(BusinessCalendar calendar) {
    this.calendar = calendar;
  }

  /** A new secret, 160 random bits as RFC 4226 recommends. */
  public byte[] newSecret() {
    byte[] secret = new byte[SECRET_BYTES];
    random.nextBytes(secret);
    return secret;
  }

  /**
   * The {@code otpauth://} address an authenticator app reads from a QR code, naming RetailOS and
   * the account.
   */
  public String uri(String account, byte[] secret) {
    String label =
        URLEncoder.encode(ISSUER + ":" + account, StandardCharsets.UTF_8).replace("+", "%20");
    return "otpauth://totp/"
        + label
        + "?secret="
        + base32(secret)
        + "&issuer="
        + ISSUER
        + "&algorithm=SHA1&digits="
        + DIGITS
        + "&period="
        + PERIOD_SECONDS;
  }

  /**
   * The step the code was made for, if it is right for now or a step either side, and after {@code
   * lastStep} ({@code null} for none yet); empty if it isn't.
   */
  public OptionalLong accepts(byte[] secret, String code, Long lastStep) {
    if (code == null || !code.matches("\\d{" + DIGITS + "}")) {
      return OptionalLong.empty();
    }
    long now = step(calendar.now());
    for (long step = now - 1; step <= now + 1; step++) {
      boolean fresh = lastStep == null || step > lastStep;
      if (fresh
          && MessageDigest.isEqual(
              code(secret, step).getBytes(StandardCharsets.US_ASCII),
              code.getBytes(StandardCharsets.US_ASCII))) {
        return OptionalLong.of(step);
      }
    }
    return OptionalLong.empty();
  }

  static long step(Instant at) {
    return Math.floorDiv(at.getEpochSecond(), PERIOD_SECONDS);
  }

  /** The code for one step (RFC 4226 section 5.3, with the step as the counter). */
  static String code(byte[] secret, long step) {
    return code(secret, step, DIGITS);
  }

  static String code(byte[] secret, long step, int digits) {
    try {
      Mac mac = Mac.getInstance("HmacSHA1");
      mac.init(new SecretKeySpec(secret, "HmacSHA1"));
      byte[] hash = mac.doFinal(java.nio.ByteBuffer.allocate(8).putLong(step).array());
      int offset = hash[hash.length - 1] & 0x0f;
      int binary =
          ((hash[offset] & 0x7f) << 24)
              | ((hash[offset + 1] & 0xff) << 16)
              | ((hash[offset + 2] & 0xff) << 8)
              | (hash[offset + 3] & 0xff);
      int otp = binary % (int) Math.pow(10, digits);
      return String.format("%0" + digits + "d", otp);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("HmacSHA1 isn't available", e);
    }
  }

  /** RFC 4648 base32 without padding, as authenticator apps take a secret. */
  static String base32(byte[] data) {
    StringBuilder out = new StringBuilder();
    int buffer = 0;
    int bits = 0;
    for (byte b : data) {
      buffer = (buffer << 8) | (b & 0xff);
      bits += 8;
      while (bits >= 5) {
        out.append(BASE32[(buffer >> (bits - 5)) & 31]);
        bits -= 5;
      }
    }
    if (bits > 0) {
      out.append(BASE32[(buffer << (5 - bits)) & 31]);
    }
    return out.toString();
  }
}
