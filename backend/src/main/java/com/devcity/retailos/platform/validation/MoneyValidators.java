package com.devcity.retailos.platform.validation;

import com.devcity.retailos.platform.money.Money;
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
 * Bean Validation's number constraints on {@link Money} (CORE-05), e.g. {@code @Positive Money
 * unitPrice}. Listed in {@code META-INF/services/jakarta.validation.ConstraintValidator}, which is
 * how Hibernate Validator finds validators for its built-in constraints on other types.
 */
public final class MoneyValidators {

  private MoneyValidators() {}

  abstract static class ForMoney<A extends Annotation> extends DecimalValidator<A, Money> {
    @Override
    BigDecimal decimal(Money value) {
      return value.amount();
    }
  }

  public static final class DecimalMinForMoney extends ForMoney<DecimalMin> {
    @Override
    Predicate<BigDecimal> rule(DecimalMin constraint) {
      return atLeast(constraint);
    }
  }

  public static final class DecimalMaxForMoney extends ForMoney<DecimalMax> {
    @Override
    Predicate<BigDecimal> rule(DecimalMax constraint) {
      return atMost(constraint);
    }
  }

  public static final class MinForMoney extends ForMoney<Min> {
    @Override
    Predicate<BigDecimal> rule(Min constraint) {
      return atLeast(constraint);
    }
  }

  public static final class MaxForMoney extends ForMoney<Max> {
    @Override
    Predicate<BigDecimal> rule(Max constraint) {
      return atMost(constraint);
    }
  }

  public static final class PositiveForMoney extends ForMoney<Positive> {
    @Override
    Predicate<BigDecimal> rule(Positive constraint) {
      return POSITIVE;
    }
  }

  public static final class PositiveOrZeroForMoney extends ForMoney<PositiveOrZero> {
    @Override
    Predicate<BigDecimal> rule(PositiveOrZero constraint) {
      return POSITIVE_OR_ZERO;
    }
  }

  public static final class NegativeForMoney extends ForMoney<Negative> {
    @Override
    Predicate<BigDecimal> rule(Negative constraint) {
      return NEGATIVE;
    }
  }

  public static final class NegativeOrZeroForMoney extends ForMoney<NegativeOrZero> {
    @Override
    Predicate<BigDecimal> rule(NegativeOrZero constraint) {
      return NEGATIVE_OR_ZERO;
    }
  }
}
