package com.devcity.retailos.platform.logging;

import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Hides personal data and secrets in log text (CORE-09, ../Doc/security.html#data-protection). It
 * is the safety net under the rule "never log PINs, passwords, tokens or full phone numbers": code
 * should not put them in a log line at all, and if it does, this masks them before the line is
 * written.
 *
 * <ul>
 *   <li>Tokens: {@code Bearer} and {@code Basic} credentials and JWTs become {@code ***}.
 *   <li>Secrets by name: the value of a field whose name ends in pin, password, secret, token, api
 *       key, otp, authorization or cookie, as in {@code pin=1234}, {@code "password":"x"} or {@code
 *       ?token=abc}, becomes {@code ***}. So does a number after the word PIN or OTP.
 *   <li>E-mails keep only the domain: {@code ***@example.com}.
 *   <li>Phone numbers keep only the last three digits: {@code ***567}.
 * </ul>
 *
 * Masking errs on the side of hiding: a long number that only looks like a phone number is masked
 * too.
 */
public final class LogMasking {

  static final String HIDDEN = "***";

  /** {@code Bearer <token>} or {@code Basic <credentials>}. */
  private static final Pattern CREDENTIALS =
      Pattern.compile("(?i)\\b(Bearer|Basic)\\s+[A-Za-z0-9._~+/=-]+");

  /** A JSON Web Token: three base64url parts, the first starting with {"…}. */
  private static final Pattern JWT =
      Pattern.compile("\\beyJ[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]*");

  /**
   * A field named like a secret, then {@code =} or {@code :}, then its value: quoted, or up to the
   * next space or separator. Group 1 is the name and the separator, group 2 the value.
   */
  private static final Pattern SECRET_FIELD =
      Pattern.compile(
          "(?i)(\\b[\\w.-]*?(?:pin|password|passwd|pwd|passcode|secret|token|api[_-]?key|otp"
              + "|authorization|cookie)(?:[_-]?hash)?\"?\\s*[:=]\\s*)"
              + "((?:(?:bearer|basic)\\s+)?(?:\"(?:[^\"\\\\]|\\\\.)*\"|[^\\s,;&}\\]]+))");

  /** A PIN or one-time code given in words: "PIN 1234". */
  private static final Pattern SECRET_NUMBER = Pattern.compile("(?i)\\b(pin|otp)\\s+\\d{4,8}\\b");

  /** Group 1 is the domain. */
  private static final Pattern EMAIL =
      Pattern.compile(
          "(?<![\\w.%+-])[A-Za-z0-9._%+-]+@([A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+)",
          Pattern.UNICODE_CHARACTER_CLASS);

  /**
   * A Sri Lankan number, local (077 123 4567, 011 2345678) or international (+94 77 123 4567,
   * 0094…), or any other international number (+44 20 7946 0958). Not part of a longer id, a
   * decimal or a receipt number such as B01-R02-0771234567.
   */
  private static final Pattern PHONE =
      Pattern.compile(
          "(?<![\\w.+/-])(?:(?:(?:\\+|00)94[ -]?|0)\\d{2}[ -]?\\d{3}[ -]?\\d{4}"
              + "|\\+\\d{1,3}(?:[ -]?\\d){6,13})(?![\\w-]|\\.\\d)");

  /**
   * A database error's row values: {@code Key (col)=(value)} and {@code Failing row contains (…)}.
   */
  private static final Pattern ROW_VALUES =
      Pattern.compile("(?i)(\\)=|failing row contains )\\((?:[^()]|\\([^()]*\\))*\\)");

  private LogMasking() {}

  /** The text with secrets and personal data hidden; {@code null} stays {@code null}. */
  public static String mask(String text) {
    if (text == null || text.isEmpty()) {
      return text;
    }
    String masked = CREDENTIALS.matcher(text).replaceAll("$1 " + HIDDEN);
    masked = JWT.matcher(masked).replaceAll(HIDDEN);
    masked = SECRET_FIELD.matcher(masked).replaceAll(LogMasking::hideValue);
    masked = SECRET_NUMBER.matcher(masked).replaceAll("$1 " + HIDDEN);
    masked = EMAIL.matcher(masked).replaceAll(HIDDEN + "@$1");
    return PHONE.matcher(masked).replaceAll(LogMasking::lastDigits);
  }

  /**
   * Text that leaves the server, in an error report (OBS-01) or a trace (OBS-02): masked as by
   * {@link #mask}, and a database error's row values are hidden too.
   */
  public static String maskOutgoing(String text) {
    if (text == null) {
      return null;
    }
    return mask(ROW_VALUES.matcher(text).replaceAll("$1(" + HIDDEN + ")"));
  }

  private static String hideValue(MatchResult field) {
    String value = field.group(2);
    String hidden = value.startsWith("\"") ? "\"" + HIDDEN + "\"" : HIDDEN;
    return Matcher.quoteReplacement(field.group(1) + hidden);
  }

  private static String lastDigits(MatchResult phone) {
    String digits = phone.group().replaceAll("\\D", "");
    return HIDDEN + digits.substring(digits.length() - 3);
  }
}
