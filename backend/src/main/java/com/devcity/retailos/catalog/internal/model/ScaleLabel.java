package com.devcity.retailos.catalog.internal.model;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Reads a label printed by a scale (CATL-06, F-704, US-07): an EAN-13 in the shop's own range,
 * starting with 2, that holds the item's PLU and its weight or price. A 12-digit UPC-A starting
 * with 2 is read as the same 13 digits with a leading 0. No driver: the layout says where each part
 * is.
 *
 * <p>The register reads labels with its own code (REGC-04); both pass the {@code weight} cases of
 * {@code shared/test-vectors/gs1.json} (ADR-012).
 */
public final class ScaleLabel {

  private static final Pattern DIGITS = Pattern.compile("\\d+");

  private ScaleLabel() {}

  /** What the label's number is. */
  public enum Kind {
    /** In the SKU's unit, e.g. kilograms. */
    WEIGHT,
    /** The line's amount, in rupees. */
    PRICE
  }

  /**
   * Where a label's parts are, counted from 0 in its 13 digits.
   *
   * @param prefixes the starts that make a code a label
   * @param decimals how many of the value's digits are after the point
   */
  public record Layout(
      List<String> prefixes,
      int pluStart,
      int pluLength,
      int valueStart,
      int valueLength,
      Kind kind,
      int decimals) {

    /**
     * US-07: prefix 20 to 29 (or 02, a UPC-A starting with 2), a 5-digit PLU, a 5-digit weight in
     * grams, the check digit. A shop's own layout comes with A-102.
     */
    public static final Layout DEFAULT =
        new Layout(
            List.of("02", "20", "21", "22", "23", "24", "25", "26", "27", "28", "29"),
            2,
            5,
            7,
            5,
            Kind.WEIGHT,
            3);
  }

  /**
   * A label read.
   *
   * @param plu as printed, with its leading zeros
   * @param value the weight or the price, with the layout's decimals (INV-03)
   * @param checkDigitOk false when the last digit doesn't match: a misread, to refuse
   */
  public record Read(String plu, Kind kind, BigDecimal value, boolean checkDigitOk) {}

  /**
   * Reads a code as a label in this layout.
   *
   * @return empty when the code isn't one: not 12 or 13 digits, or outside the layout's prefixes
   */
  public static Read read(String raw, Layout layout) {
    String code = raw == null ? "" : raw.strip();
    if (!DIGITS.matcher(code).matches() || (code.length() != 12 && code.length() != 13)) {
      return null;
    }
    String digits = code.length() == 12 ? "0" + code : code;
    if (layout.prefixes().stream().noneMatch(digits::startsWith)) {
      return null;
    }
    String plu = digits.substring(layout.pluStart(), layout.pluStart() + layout.pluLength());
    String value =
        digits.substring(layout.valueStart(), layout.valueStart() + layout.valueLength());
    return new Read(
        plu,
        layout.kind(),
        new BigDecimal(new BigInteger(value), layout.decimals()),
        BarcodeFormat.checkDigitOk(digits));
  }
}
