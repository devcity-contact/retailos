package com.devcity.retailos.catalog.internal.model;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * How each kind of barcode is written and checked (CATL-05, F-101). GS1 numbers (EAN-13, UPC-A and
 * the GTIN of a 2D code) end in a check digit, computed with weights 3 and 1 from the right. A
 * product's EAN-13 and the GTIN-14 in its 2D code are the same number with a leading 0, so they are
 * one code: {@link #sameCodes} gives every way a code is stored, for finding it and for refusing it
 * twice.
 */
public final class BarcodeFormat {

  private static final Pattern DIGITS = Pattern.compile("\\d+");
  private static final Pattern INTERNAL = Pattern.compile("[A-Za-z0-9._-]{1,64}");

  private BarcodeFormat() {}

  /** What {@link #check} found: the code as it is stored, or what is wrong with it. */
  public record Checked(String code, Problem problem) {

    public boolean ok() {
      return problem == null;
    }
  }

  public enum Problem {
    /** Wrong length or characters for its type. */
    FORMAT,
    /** A GS1 number whose last digit doesn't match the rest. */
    CHECK_DIGIT
  }

  /**
   * Checks a code typed or scanned for a type and writes it as it is stored: an EAN-13 as 13 digits
   * (a 12-digit UPC-A gets a leading 0), a GS1 GTIN as 14 digits (8, 12, 13 or 14 given, padded
   * with leading zeros, or a whole GS1 element string, whose (01) GTIN it keeps), a PLU and an
   * internal code as given, without spaces around.
   */
  public static Checked check(Barcode.Type type, String raw) {
    String code = raw == null ? "" : raw.strip();
    return switch (type) {
      case EAN13 -> {
        if (!DIGITS.matcher(code).matches() || (code.length() != 12 && code.length() != 13)) {
          yield new Checked(null, Problem.FORMAT);
        }
        yield gs1(code.length() == 12 ? "0" + code : code, 13);
      }
      case GS1_DM -> {
        if (Gs1.isElementString(raw)) {
          // A whole 2D code scanned (CATL-06): its GTIN is kept; batch and expiry change with
          // every delivery.
          Gs1.Parsed parsed = Gs1.parse(raw, null);
          if (parsed.problem() == Gs1.Problem.CHECK_DIGIT) {
            yield new Checked(null, Problem.CHECK_DIGIT);
          }
          if (!parsed.ok() || parsed.gtin() == null) {
            yield new Checked(null, Problem.FORMAT);
          }
          yield new Checked(parsed.gtin(), null);
        }
        int n = code.length();
        if (!DIGITS.matcher(code).matches() || (n != 8 && n != 12 && n != 13 && n != 14)) {
          yield new Checked(null, Problem.FORMAT);
        }
        yield gs1("0".repeat(14 - n) + code, 14);
      }
      case PLU ->
          DIGITS.matcher(code).matches() && code.length() <= 6
              ? new Checked(code, null)
              : new Checked(null, Problem.FORMAT);
      case INTERNAL ->
          INTERNAL.matcher(code).matches()
              ? new Checked(code, null)
              : new Checked(null, Problem.FORMAT);
    };
  }

  private static Checked gs1(String code, int length) {
    return checkDigitOk(code) && code.length() == length
        ? new Checked(code, null)
        : new Checked(null, Problem.CHECK_DIGIT);
  }

  /** Whether a GS1 number's last digit is the check digit of the others. */
  static boolean checkDigitOk(String digits) {
    int sum = 0;
    int weight = 3;
    for (int i = digits.length() - 2; i >= 0; i--) {
      sum += (digits.charAt(i) - '0') * weight;
      weight = 4 - weight;
    }
    return (10 - sum % 10) % 10 == digits.charAt(digits.length() - 1) - '0';
  }

  /**
   * Every stored code a scanned or stored code is the same as: itself; for a GS1 number of 8, 12,
   * 13 or 14 digits, its GTIN-14 and, when that starts with 0, its EAN-13 too.
   */
  public static Set<String> sameCodes(String raw) {
    String code = raw == null ? "" : raw.strip();
    Set<String> same = new LinkedHashSet<>();
    same.add(code);
    int n = code.length();
    if (DIGITS.matcher(code).matches() && (n == 8 || n == 12 || n == 13 || n == 14)) {
      String gtin = "0".repeat(14 - n) + code;
      same.add(gtin);
      if (gtin.charAt(0) == '0') {
        same.add(gtin.substring(1));
      }
    }
    return same;
  }
}
