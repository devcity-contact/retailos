package com.devcity.retailos.platform.paging;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** A {@link Period}'s {@code to} is not before its {@code from}; the error is on {@code to}. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = PeriodInOrder.Check.class)
public @interface PeriodInOrder {

  String message() default "to is before from";

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};

  /** Checks the order and puts a broken one on the {@code to} field. */
  final class Check implements ConstraintValidator<PeriodInOrder, Period> {

    @Override
    public boolean isValid(Period period, ConstraintValidatorContext context) {
      if (period == null
          || period.from() == null
          || period.to() == null
          || !period.to().isBefore(period.from())) {
        return true;
      }
      context.disableDefaultConstraintViolation();
      context
          .buildConstraintViolationWithTemplate(context.getDefaultConstraintMessageTemplate())
          .addPropertyNode("to")
          .addConstraintViolation();
      return false;
    }
  }
}
