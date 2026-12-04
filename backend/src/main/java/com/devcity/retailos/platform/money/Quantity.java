package com.devcity.retailos.platform.money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * A quantity of stock or of a sale line, always 3 decimal places (CORE-01, INV-03): pieces, or
 * weights in kg to the gram.
 *
 * <p>Stored as {@code numeric(14,3)} (../Doc/data-model.html#conventions). Every value is rounded
 * to 3 places with {@link RoundingMode#HALF_UP} when it is made, so two equal quantities are always
 * {@link #equals equal}. Negative quantities are allowed: stock movements are signed (INV-04).
 *
 * @param value the quantity, scale 3
 */
public record Quantity(BigDecimal value) implements Comparable<Quantity> {

  /** Decimal places of every quantity, as in {@code numeric(14,3)}. */
  public static final int SCALE = 3;

  public static final RoundingMode ROUNDING = RoundingMode.HALF_UP;

  /** {@code numeric(14,3)} holds at most 11 digits before the point. Keep it above ZERO. */
  private static final BigDecimal LIMIT = BigDecimal.TEN.pow(11);

  public static final Quantity ZERO = new Quantity(BigDecimal.ZERO);

  public static final Quantity ONE = new Quantity(BigDecimal.ONE);

  /** Rounds {@code value} to 3 places; refuses a value too large for {@code numeric(14,3)}. */
  public Quantity {
    Objects.requireNonNull(value, "value");
    value = value.setScale(SCALE, ROUNDING);
    if (value.abs().compareTo(LIMIT) >= 0) {
      throw new ArithmeticException("Quantity out of range for numeric(14,3): " + value);
    }
  }

  /** From a decimal string such as {@code "1.250"}, the form quantities take in JSON (INV-03). */
  public static Quantity of(String value) {
    return new Quantity(new BigDecimal(value));
  }

  public static Quantity of(BigDecimal value) {
    return new Quantity(value);
  }

  /** A whole number of pieces. */
  public static Quantity of(long pieces) {
    return new Quantity(BigDecimal.valueOf(pieces));
  }

  public Quantity plus(Quantity other) {
    return new Quantity(value.add(other.value));
  }

  public Quantity minus(Quantity other) {
    return new Quantity(value.subtract(other.value));
  }

  public Quantity negate() {
    return new Quantity(value.negate());
  }

  /** Multiplied by a factor, e.g. a unit conversion (1 box = 12), rounded to 3 places. */
  public Quantity times(BigDecimal factor) {
    return new Quantity(value.multiply(factor));
  }

  public boolean isZero() {
    return value.signum() == 0;
  }

  public boolean isPositive() {
    return value.signum() > 0;
  }

  public boolean isNegative() {
    return value.signum() < 0;
  }

  @Override
  public int compareTo(Quantity other) {
    return value.compareTo(other.value);
  }

  /** The quantity with its 3 decimal places, e.g. {@code 1.250}; never scientific notation. */
  @Override
  public String toString() {
    return value.toPlainString();
  }
}
