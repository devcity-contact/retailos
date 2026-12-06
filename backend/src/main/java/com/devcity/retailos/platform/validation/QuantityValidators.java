package com.devcity.retailos.platform.validation;

import com.devcity.retailos.platform.money.Quantity;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Negative;
import jakarta.validation.constraints.NegativeOrZero;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.lang.annotation.Annotation;
import java.math.BigDecimal;
import java.util.function.Predicate;

/**
 * Bean Validation's number constraints on {@link Quantity} (CORE-05), e.g.
 * {@code @DecimalMin("0.001") Quantity quantity}. Listed in {@code
 * META-INF/services/jakarta.validation.ConstraintValidator}, which is how Hibernate Validator finds
 * validators for its built-in constraints on other types.
 */
public final class QuantityValidators {

  private QuantityValidators() {}

  abstract static class ForQuantity<A extends Annotation> extends DecimalValidator<A, Quantity> {
    @Override
    BigDecimal decimal(Quantity value) {
      return value.value();
    }
  }

  public static final class DecimalMinForQuantity extends ForQuantity<DecimalMin> {
    @Override
    Predicate<BigDecimal> rule(DecimalMin constraint) {
      return atLeast(constraint);
    }
  }

  public static final class DecimalMaxForQuantity extends ForQuantity<DecimalMax> {
    @Override
    Predicate<BigDecimal> rule(DecimalMax constraint) {
      return atMost(constraint);
    }
  }

  public static final class MinForQuantity extends ForQuantity<Min> {
    @Override
    Predicate<BigDecimal> rule(Min constraint) {
      return atLeast(constraint);
    }
  }

  public static final class MaxForQuantity extends ForQuantity<Max> {
    @Override
    Predicate<BigDecimal> rule(Max constraint) {
      return atMost(constraint);
    }
  }

  public static final class PositiveForQuantity extends ForQuantity<Positive> {
    @Override
    Predicate<BigDecimal> rule(Positive constraint) {
      return POSITIVE;
    }
  }

  public static final class PositiveOrZeroForQuantity extends ForQuantity<PositiveOrZero> {
    @Override
    Predicate<BigDecimal> rule(PositiveOrZero constraint) {
      return POSITIVE_OR_ZERO;
    }
  }

  public static final class NegativeForQuantity extends ForQuantity<Negative> {
    @Override
    Predicate<BigDecimal> rule(Negative constraint) {
      return NEGATIVE;
    }
  }

  public static final class NegativeOrZeroForQuantity extends ForQuantity<NegativeOrZero> {
    @Override
    Predicate<BigDecimal> rule(NegativeOrZero constraint) {
      return NEGATIVE_OR_ZERO;
    }
  }
}
