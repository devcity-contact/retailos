package com.devcity.retailos.platform.error;

import java.util.List;
import java.util.Objects;

/**
 * One field error of a {@code VAL-001} problem (CORE-05), before it is put in the caller's
 * language. {@link ProblemWriter} shows it as {@code {"field", "code", "message"}}, the message
 * coming from {@code validation.<CODE>} in the message bundles with {@code args} filled in.
 *
 * @param field the path in the request, as the admin forms read it: {@code lines[0].quantity};
 *     empty for the request as a whole
 * @param code one of {@link #CODES}, the same set the admin app's own form checks use
 * @param args values for the message, e.g. the minimum length
 */
public record InvalidField(String field, String code, List<Object> args) {

  public static final String REQUIRED = "REQUIRED";
  public static final String TOO_SHORT = "TOO_SHORT";
  public static final String TOO_LONG = "TOO_LONG";
  public static final String TOO_SMALL = "TOO_SMALL";
  public static final String TOO_SMALL_EXCLUSIVE = "TOO_SMALL_EXCLUSIVE";
  public static final String TOO_BIG = "TOO_BIG";
  public static final String TOO_BIG_EXCLUSIVE = "TOO_BIG_EXCLUSIVE";
  public static final String TOO_FEW = "TOO_FEW";
  public static final String TOO_MANY = "TOO_MANY";
  public static final String INVALID_EMAIL = "INVALID_EMAIL";
  public static final String INVALID = "INVALID";
  public static final String UNKNOWN_FIELD = "UNKNOWN_FIELD";

  /** A new password that is on the list of breached passwords (AUTN-02). */
  public static final String BREACHED_PASSWORD = "BREACHED_PASSWORD";

  /** A staff PIN that isn't 4 to 6 digits (AUTN-16). */
  public static final String PIN_FORMAT = "PIN_FORMAT";

  /** A staff PIN that is too easy to guess, such as 1111 or 1234 (AUTN-16). */
  public static final String PIN_TOO_SIMPLE = "PIN_TOO_SIMPLE";

  /**
   * A category with subcategories, which can't go under another category (the tree has two levels)
   * or be archived while any of them is active (CATL-01).
   */
  public static final String HAS_SUBCATEGORIES = "HAS_SUBCATEGORIES";

  /** A unit stock or sales are kept in, whose decimals can't change (CATL-02). */
  public static final String UNIT_IN_USE = "UNIT_IN_USE";

  /** A number with more decimal places than its unit allows; args: the places allowed (CATL-02). */
  public static final String TOO_MANY_DECIMALS = "TOO_MANY_DECIMALS";

  /** Sold by weight, on a unit counted in whole numbers (CATL-04). */
  public static final String WEIGHT_UNIT = "WEIGHT_UNIT";

  /** Archiving a product's last active SKU (CATL-04). */
  public static final String LAST_SKU = "LAST_SKU";

  /** A barcode of the wrong length or characters for its type; args: the type (CATL-05). */
  public static final String BARCODE_FORMAT = "BARCODE_FORMAT";

  /** A GS1 barcode whose last digit doesn't match the others (CATL-05). */
  public static final String CHECK_DIGIT = "CHECK_DIGIT";

  /** A barcode another SKU of the shop has; args: its product and SKU code (CATL-05). */
  public static final String BARCODE_TAKEN = "BARCODE_TAKEN";

  /** Removing a pack a barcode is on; args: the pack's unit (CATL-05). */
  public static final String PACK_HAS_BARCODE = "PACK_HAS_BARCODE";

  /** A name another record of the shop already has, such as a role's (AUTZ-02). */
  public static final String NAME_TAKEN = "NAME_TAKEN";

  /**
   * An e-mail address another account already signs in with: one shop per e-mail (AUTN-07), so a
   * person invited twice, to this shop or another, is refused (AUTZ-07).
   */
  public static final String EMAIL_TAKEN = "EMAIL_TAKEN";

  /** A code another branch, or another register of the branch, already has (DEVC-01). */
  public static final String CODE_TAKEN = "CODE_TAKEN";

  /** A file that isn't a PNG or JPEG image, by its first bytes and header (BIZ-03). */
  public static final String IMAGE_TYPE = "IMAGE_TYPE";

  /** Every code; {@code ErrorCatalogTest} checks each has its message. */
  public static final List<String> CODES =
      List.of(
          REQUIRED,
          TOO_SHORT,
          TOO_LONG,
          TOO_SMALL,
          TOO_SMALL_EXCLUSIVE,
          TOO_BIG,
          TOO_BIG_EXCLUSIVE,
          TOO_FEW,
          TOO_MANY,
          INVALID_EMAIL,
          INVALID,
          UNKNOWN_FIELD,
          BREACHED_PASSWORD,
          PIN_FORMAT,
          PIN_TOO_SIMPLE,
          NAME_TAKEN,
          EMAIL_TAKEN,
          CODE_TAKEN,
          IMAGE_TYPE,
          HAS_SUBCATEGORIES,
          UNIT_IN_USE,
          TOO_MANY_DECIMALS,
          WEIGHT_UNIT,
          LAST_SKU,
          BARCODE_FORMAT,
          CHECK_DIGIT,
          BARCODE_TAKEN,
          PACK_HAS_BARCODE);

  public InvalidField {
    Objects.requireNonNull(field, "field");
    if (!CODES.contains(code)) {
      throw new IllegalArgumentException("Unknown field error code: " + code);
    }
    args = List.copyOf(args);
  }

  public static InvalidField of(String field, String code, Object... args) {
    return new InvalidField(field, code, List.of(args));
  }
}
