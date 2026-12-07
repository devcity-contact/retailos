package com.devcity.retailos.platform.validation;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.platform.money.Money;
import com.devcity.retailos.platform.money.Quantity;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Negative;
import jakarta.validation.constraints.NegativeOrZero;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** CORE-05: Bean Validation's number constraints work on Money and Quantity like on BigDecimal. */
class DecimalConstraintsTest {

  record Line(
      @Positive Money unitPrice,
      @PositiveOrZero Money discount,
      @DecimalMin(value = "0", inclusive = false) Money deposit,
      @DecimalMax(value = "100", inclusive = false) Money tip,
      @DecimalMin("0.001") @DecimalMax("9999") Quantity quantity,
      @Min(1) @Max(100) Quantity cases,
      @Negative Money refund,
      @NegativeOrZero Quantity adjustment) {}

  static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();
  static final Validator VALIDATOR = FACTORY.getValidator();

  @AfterAll
  static void close() {
    FACTORY.close();
  }

  /** A valid line with one field changed: "field=value". */
  static Line lineWith(String change) {
    String field = change.substring(0, change.indexOf('='));
    String value = change.substring(change.indexOf('=') + 1);
    return new Line(
        money("unitPrice", field, value, "0.0001"),
        money("discount", field, value, "0"),
        money("deposit", field, value, "0.0001"),
        money("tip", field, value, "99.9999"),
        quantity("quantity", field, value, "0.001"),
        quantity("cases", field, value, "1"),
        money("refund", field, value, "-0.0001"),
        quantity("adjustment", field, value, "0"));
  }

  static Money money(String name, String field, String value, String valid) {
    String text = name.equals(field) ? value : valid;
    return text.equals("null") ? null : Money.of(text);
  }

  static Quantity quantity(String name, String field, String value, String valid) {
    String text = name.equals(field) ? value : valid;
    return text.equals("null") ? null : Quantity.of(text);
  }

  static List<String> violations(Line line) {
    return VALIDATOR.validate(line).stream()
        .map(DecimalConstraintsTest::describe)
        .sorted()
        .toList();
  }

  static String describe(ConstraintViolation<Line> violation) {
    return violation.getPropertyPath()
        + " "
        + violation.getConstraintDescriptor().getAnnotation().annotationType().getSimpleName();
  }

  @Test
  void aLineAtEveryLimitIsValid() {
    assertThat(violations(lineWith("none=0"))).isEmpty();
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource({
    "unitPrice=0,          unitPrice Positive",
    "unitPrice=-1,         unitPrice Positive",
    "discount=-0.0001,     discount PositiveOrZero",
    "deposit=0,            deposit DecimalMin",
    "tip=100,              tip DecimalMax",
    "quantity=0,           quantity DecimalMin",
    "quantity=9999.001,    quantity DecimalMax",
    "cases=0.999,          cases Min",
    "cases=100.001,        cases Max",
    "refund=0,             refund Negative",
    "adjustment=0.001,     adjustment NegativeOrZero"
  })
  void eachConstraintChecksTheDecimalInside(String change, String expected) {
    assertThat(violations(lineWith(change))).containsExactly(expected);
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource({"unitPrice=null", "quantity=null", "refund=null", "cases=null"})
  void anEmptyValueIsLeftToNotNull(String change) {
    assertThat(violations(lineWith(change))).isEmpty();
  }
}
