package com.devcity.retailos.platform.money;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** CORE-01, INV-03, BR-03: money is scale 4, HALF_UP, as in shared/test-vectors/rounding.json. */
class MoneyTest {

  static Stream<Arguments> money() {
    return RoundingVectors.cases("money", "input", "expected");
  }

  static Stream<Arguments> lineAmount() {
    return RoundingVectors.cases("lineAmount", "unitPrice", "quantity", "expected");
  }

  static Stream<Arguments> roundedToCents() {
    return RoundingVectors.cases("roundedToCents", "amount", "expected");
  }

  static Stream<Arguments> roundedToRupees() {
    return RoundingVectors.cases("roundedToRupees", "amount", "expected");
  }

  @ParameterizedTest(name = "{0} is {1}")
  @MethodSource
  void money(String input, String expected) {
    assertThat(Money.of(input)).hasToString(expected);
  }

  @ParameterizedTest(name = "{0} x {1} = {2}")
  @MethodSource
  void lineAmount(String unitPrice, String quantity, String expected) {
    assertThat(Money.of(unitPrice).times(Quantity.of(quantity))).hasToString(expected);
  }

  @ParameterizedTest(name = "{0} to cents is {1}")
  @MethodSource
  void roundedToCents(String amount, String expected) {
    assertThat(Money.of(amount).roundedToCents()).hasToString(expected);
  }

  @ParameterizedTest(name = "{0} to rupees is {1}")
  @MethodSource
  void roundedToRupees(String amount, String expected) {
    assertThat(Money.of(amount).roundedToRupees()).hasToString(expected);
  }

  @Test
  void equalAmountsAreEqualWhateverTheirWrittenScale() {
    assertThat(Money.of("1.5"))
        .isEqualTo(Money.of("1.50000"))
        .isEqualTo(Money.of(new BigDecimal("15E-1")));
    assertThat(Money.of("1.5")).hasSameHashCodeAs(Money.of("1.500"));
    assertThat(Money.of("1.5").amount().scale()).isEqualTo(Money.SCALE);
  }

  @Test
  void addsSubtractsAndNegates() {
    Money total = Money.of("100").plus(Money.of("0.0001")).minus(Money.of("50.5"));
    assertThat(total).hasToString("49.5001");
    assertThat(total.negate()).hasToString("-49.5001");
    assertThat(Money.ZERO.minus(Money.of("1")).isNegative()).isTrue();
  }

  @Test
  void multipliesAndDividesByFactorsRoundingToFourPlaces() {
    assertThat(Money.of("100").times(new BigDecimal("0.18"))).hasToString("18.0000");
    assertThat(Money.of("10").dividedBy(new BigDecimal("3"))).hasToString("3.3333");
    assertThat(Money.of("20").dividedBy(new BigDecimal("3"))).hasToString("6.6667");
  }

  @Test
  void cashRoundingDifferenceIsItsOwnLine() {
    Money total = Money.of("1249.60");
    Money rounding = total.roundedToRupees().minus(total);
    assertThat(rounding).hasToString("0.4000");
    assertThat(total.plus(rounding)).isEqualTo(Money.of("1250"));
  }

  @Test
  void comparesByValue() {
    assertThat(Money.of("2")).isGreaterThan(Money.of("1.9999"));
    assertThat(Money.of("0").isZero()).isTrue();
    assertThat(Money.of("0.0001").isPositive()).isTrue();
  }

  @Test
  void neverPrintsScientificNotation() {
    assertThat(Money.of(new BigDecimal("1E+6"))).hasToString("1000000.0000");
    assertThat(Money.of(new BigDecimal("1E-4"))).hasToString("0.0001");
  }

  @Test
  void refusesAmountsTooLargeForTheColumn() {
    assertThat(Money.of("999999999999999.9999")).hasToString("999999999999999.9999");
    assertThatThrownBy(() -> Money.of("1000000000000000"))
        .isInstanceOf(ArithmeticException.class)
        .hasMessageContaining("numeric(19,4)");
    assertThatThrownBy(() -> Money.of("999999999999999.99995"))
        .isInstanceOf(ArithmeticException.class);
  }

  @Test
  void refusesNull() {
    assertThatThrownBy(() -> Money.of((BigDecimal) null)).isInstanceOf(NullPointerException.class);
  }
}
