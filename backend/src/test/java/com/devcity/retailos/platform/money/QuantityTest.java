package com.devcity.retailos.platform.money;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** CORE-01, INV-03: quantities are scale 3, HALF_UP, as in shared/test-vectors/rounding.json. */
class QuantityTest {

  static Stream<Arguments> quantity() {
    return RoundingVectors.cases("quantity", "input", "expected");
  }

  @ParameterizedTest(name = "{0} is {1}")
  @MethodSource
  void quantity(String input, String expected) {
    assertThat(Quantity.of(input)).hasToString(expected);
  }

  @Test
  void wholePiecesAndEquality() {
    assertThat(Quantity.of(12)).hasToString("12.000").isEqualTo(Quantity.of("12"));
    assertThat(Quantity.ONE.value().scale()).isEqualTo(Quantity.SCALE);
  }

  @Test
  void addsSubtractsAndNegatesForSignedStockMovements() {
    Quantity left = Quantity.of("5").minus(Quantity.of("7.250"));
    assertThat(left).hasToString("-2.250");
    assertThat(left.isNegative()).isTrue();
    assertThat(left.negate().plus(Quantity.ONE)).hasToString("3.250");
  }

  @Test
  void convertsUnitsByAFactor() {
    assertThat(Quantity.of(3).times(new BigDecimal("12"))).hasToString("36.000");
    assertThat(Quantity.of("1.5").times(new BigDecimal("0.3333"))).hasToString("0.500");
  }

  @Test
  void comparesByValue() {
    assertThat(Quantity.of("1.001")).isGreaterThan(Quantity.ONE);
    assertThat(Quantity.ZERO.isZero()).isTrue();
    assertThat(Quantity.ONE.isPositive()).isTrue();
  }

  @Test
  void refusesQuantitiesTooLargeForTheColumn() {
    assertThat(Quantity.of("99999999999.999")).hasToString("99999999999.999");
    assertThatThrownBy(() -> Quantity.of("100000000000"))
        .isInstanceOf(ArithmeticException.class)
        .hasMessageContaining("numeric(14,3)");
  }
}
