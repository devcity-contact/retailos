package com.devcity.retailos.platform.money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * An amount of money in the tenant's currency (LKR), always 4 decimal places (CORE-01, INV-03).
 *
 * <p>Stored as {@code numeric(19,4)} (../Doc/data-model.html#conventions). Every value is rounded
 * to 4 places with {@link RoundingMode#HALF_UP} when it is made, so two equal amounts are always
 * {@link #equals equal}. Line amounts are worked out at 4 places and rounded to cents only for
 * display and totals ({@link #roundedToCents()}, BR-03). The register rounds the same way with
 * decimal.js; {@code shared/test-vectors/rounding.json} keeps the two in step.
 *
 * <p>There is no currency field: a tenant has one currency, stored on documents for the future.
 *
 * @param amount the amount, scale 4
 */
public record Money(BigDecimal amount) implements Comparable<Money> {

  /** Decimal places of every amount, as in {@code numeric(19,4)}. */
  public static final int SCALE = 4;

  /** The one rounding rule for money (BR-03); decimal.js {@code ROUND_HALF_UP} rounds the same. */
  public static final RoundingMode ROUNDING = RoundingMode.HALF_UP;

  /** {@code numeric(19,4)} holds at most 15 digits before the point. Keep it above ZERO. */
  private static final BigDecimal LIMIT = BigDecimal.TEN.pow(15);

  public static final Money ZERO = new Money(BigDecimal.ZERO);

  /** Rounds {@code amount} to 4 places; refuses a value too large for {@code numeric(19,4)}. */
  public Money {
    Objects.requireNonNull(amount, "amount");
    amount = amount.setScale(SCALE, ROUNDING);
    if (amount.abs().compareTo(LIMIT) >= 0) {
      throw new ArithmeticException("Money out of range for numeric(19,4): " + amount);
    }
  }

  /** From a decimal string such as {@code "1250.50"}, the form money takes in JSON (INV-03). */
  public static Money of(String amount) {
    return new Money(new BigDecimal(amount));
  }

  public static Money of(BigDecimal amount) {
    return new Money(amount);
  }

  public Money plus(Money other) {
    return new Money(amount.add(other.amount));
  }

  public Money minus(Money other) {
    return new Money(amount.subtract(other.amount));
  }

  public Money negate() {
    return new Money(amount.negate());
  }

  /** A line amount: unit price × quantity, worked out exactly and then rounded to 4 places. */
  public Money times(Quantity quantity) {
    return new Money(amount.multiply(quantity.value()));
  }

  /**
   * Multiplied by a factor such as a rate ({@code 0.18}) or a unit conversion, rounded to 4 places.
   */
  public Money times(BigDecimal factor) {
    return new Money(amount.multiply(factor));
  }

  /** Divided by {@code divisor}, rounded to 4 places. */
  public Money dividedBy(BigDecimal divisor) {
    return new Money(amount.divide(divisor, SCALE, ROUNDING));
  }

  /** Rounded to cents, for display and totals (BR-03): {@code 12.3450} becomes {@code 12.3500}. */
  public Money roundedToCents() {
    return new Money(amount.setScale(2, ROUNDING));
  }

  /**
   * Rounded to whole rupees, for optional cash rounding (BR-03). The difference is recorded as a
   * separate rounding line: {@code rounded.minus(total)}.
   */
  public Money roundedToRupees() {
    return new Money(amount.setScale(0, ROUNDING));
  }

  public boolean isZero() {
    return amount.signum() == 0;
  }

  public boolean isPositive() {
    return amount.signum() > 0;
  }

  public boolean isNegative() {
    return amount.signum() < 0;
  }

  @Override
  public int compareTo(Money other) {
    return amount.compareTo(other.amount);
  }

  /** The amount with its 4 decimal places, e.g. {@code 1250.5000}; never scientific notation. */
  @Override
  public String toString() {
    return amount.toPlainString();
  }
}
