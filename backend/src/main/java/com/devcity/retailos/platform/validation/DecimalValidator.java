package com.devcity.retailos.platform.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.lang.annotation.Annotation;
import java.math.BigDecimal;
import java.util.function.Predicate;

/**
 * A Bean Validation number constraint checked on the decimal inside one of our types (CORE-05):
 * {@code @Positive Money price} compares {@code price.amount()} with zero. Bean Validation only
 * knows {@code BigDecimal} and other numbers, so without these a constraint on {@code Money} or
 * {@code Quantity} fails at request time. An empty value ({@code null}) passes: that is
 * {@code @NotNull}'s job.
 *
 * @param <A> the constraint
 * @param <T> our type, e.g. {@code Money}
 */
abstract class DecimalValidator<A extends Annotation, T> implements ConstraintValidator<A, T> {

  private Predicate<BigDecimal> rule;

  /** The rule the constraint sets, e.g. "at least 0.01". */
  abstract Predicate<BigDecimal> rule(A constraint);

  /** The decimal inside the value. */
  abstract BigDecimal decimal(T value);

  @Override
  public void initialize(A constraint) {
    rule = rule(constraint);
  }

  @Override
  public boolean isValid(T value, ConstraintValidatorContext context) {
    return value == null || rule.test(decimal(value));
  }

  static Predicate<BigDecimal> atLeast(DecimalMin constraint) {
    BigDecimal limit = new BigDecimal(constraint.value());
    return constraint.inclusive()
        ? decimal -> decimal.compareTo(limit) >= 0
        : decimal -> decimal.compareTo(limit) > 0;
  }

  static Predicate<BigDecimal> atMost(DecimalMax constraint) {
    BigDecimal limit = new BigDecimal(constraint.value());
    return constraint.inclusive()
        ? decimal -> decimal.compareTo(limit) <= 0
        : decimal -> decimal.compareTo(limit) < 0;
  }

  static Predicate<BigDecimal> atLeast(Min constraint) {
    BigDecimal limit = BigDecimal.valueOf(constraint.value());
    return decimal -> decimal.compareTo(limit) >= 0;
  }

  static Predicate<BigDecimal> atMost(Max constraint) {
    BigDecimal limit = BigDecimal.valueOf(constraint.value());
    return decimal -> decimal.compareTo(limit) <= 0;
  }

  static final Predicate<BigDecimal> POSITIVE = decimal -> decimal.signum() > 0;
  static final Predicate<BigDecimal> POSITIVE_OR_ZERO = decimal -> decimal.signum() >= 0;
  static final Predicate<BigDecimal> NEGATIVE = decimal -> decimal.signum() < 0;
  static final Predicate<BigDecimal> NEGATIVE_OR_ZERO = decimal -> decimal.signum() <= 0;
}
