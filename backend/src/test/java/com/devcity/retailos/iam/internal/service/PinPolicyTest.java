package com.devcity.retailos.iam.internal.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.platform.error.InvalidField;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** AUTN-16: a PIN is 4 to 6 digits, and not one guessed first. */
class PinPolicyTest {

  final PinPolicy policy = new PinPolicy();

  String code(String pin) {
    var problems = policy.check("pin", pin);
    return problems.isEmpty() ? "OK" : problems.getFirst().code();
  }

  @ParameterizedTest
  @ValueSource(strings = {"1357", "2580", "90210", "713864", "4096"})
  void fourToSixDigitsThatAreNotObviousAreFine(String pin) {
    assertThat(code(pin)).isEqualTo("OK");
  }

  @ParameterizedTest
  @ValueSource(strings = {"123", "1234567", "12a4", "12 45", "١٢٣٤"})
  void anythingButFourToSixDigitsIsRefused(String pin) {
    assertThat(code(pin)).isEqualTo(InvalidField.PIN_FORMAT);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "0000", "1111", "999999", "1234", "3456", "123456", "4321", "987654", "1212", "909090"
      })
  void repeatedRunningOrAlternatingDigitsAreTooSimple(String pin) {
    assertThat(code(pin)).isEqualTo(InvalidField.PIN_TOO_SIMPLE);
  }

  @ParameterizedTest
  @ValueSource(strings = {""})
  void anEmptyPinIsRequired(String pin) {
    assertThat(code(pin)).isEqualTo(InvalidField.REQUIRED);
  }
}
