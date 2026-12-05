package com.devcity.retailos.platform.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devcity.retailos.platform.money.Money;
import com.devcity.retailos.platform.money.Quantity;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.exc.MismatchedInputException;
import tools.jackson.databind.exc.UnrecognizedPropertyException;
import tools.jackson.databind.json.JsonMapper;

/** CORE-02, INV-03: decimals as strings, times in ISO-8601 UTC, strict commands. */
class JsonSettingsTest {

  /** A typical command: a sale line. */
  record Line(Money unitPrice, Quantity quantity, BigDecimal taxRate, Instant at, LocalDate day) {}

  private final JsonMapper json = JsonSettings.configure(JsonMapper.builder()).build();

  private static final String LINE =
      """
      {"unitPrice":"320.0000","quantity":"1.250","taxRate":"0.18",\
      "at":"2026-11-19T04:12:09.120Z","day":"2026-11-19"}\
      """;

  @Test
  void writesMoneyQuantityAndDecimalsAsStringsAndTimesInUtcWithMilliseconds() {
    Line line =
        new Line(
            Money.of("320"),
            Quantity.of("1.25"),
            new BigDecimal("0.18"),
            Instant.parse("2026-11-19T04:12:09.12Z"),
            LocalDate.of(2026, 11, 19));

    assertThat(json.writeValueAsString(line)).isEqualTo(LINE);
  }

  @Test
  void readsTheSameJsonBack() {
    Line line = json.readValue(LINE, Line.class);

    assertThat(line.unitPrice()).isEqualTo(Money.of("320"));
    assertThat(line.quantity()).isEqualTo(Quantity.of("1.25"));
    assertThat(line.taxRate()).isEqualByComparingTo("0.18");
    assertThat(line.at()).isEqualTo(Instant.parse("2026-11-19T04:12:09.120Z"));
    assertThat(line.day()).isEqualTo(LocalDate.of(2026, 11, 19));
  }

  @Test
  void writesWholeSecondsAndMicrosecondsAsExactlyThreeDigits() {
    assertThat(json.writeValueAsString(Instant.parse("2026-11-19T04:12:09Z")))
        .isEqualTo("\"2026-11-19T04:12:09.000Z\"");
    assertThat(json.writeValueAsString(Instant.parse("2026-11-19T04:12:09.123456Z")))
        .isEqualTo("\"2026-11-19T04:12:09.123Z\"");
  }

  @Test
  void readsATimeWithAnOffsetAsUtc() {
    assertThat(json.readValue("\"2026-11-19T09:42:09.120+05:30\"", Instant.class))
        .isEqualTo(Instant.parse("2026-11-19T04:12:09.120Z"));
  }

  @ParameterizedTest(name = "money {0} is refused")
  @ValueSource(
      strings = {
        "320.5", // a JSON number: may already have lost precision (INV-03)
        "\"320.12345\"", // more than 4 decimal places: never silently rounded
        "\"1E3\"", // exponent
        "\" 320\"", // spaces
        "\"320,00\"", // comma
        "\"\"",
        "true"
      })
  void refusesMoneyThatIsNotAPlainDecimalString(String value) {
    assertThatThrownBy(() -> json.readValue(value, Money.class))
        .isInstanceOf(MismatchedInputException.class);
  }

  @Test
  void refusesAQuantityWithMoreThanThreeDecimals() {
    assertThatThrownBy(() -> json.readValue("\"1.2345\"", Quantity.class))
        .isInstanceOf(MismatchedInputException.class)
        .hasMessageContaining("more than 3 decimal places");
    assertThat(json.readValue("\"1.2500\"", Quantity.class)).isEqualTo(Quantity.of("1.25"));
  }

  @Test
  void refusesAPlainDecimalAsANumber() {
    assertThatThrownBy(() -> json.readValue("0.18", BigDecimal.class))
        .isInstanceOf(MismatchedInputException.class)
        .hasMessageContaining("never a number");
  }

  @ParameterizedTest(name = "time {0} is refused")
  @ValueSource(strings = {"\"2026-11-19T04:12:09\"", "1763525529120", "\"19/11/2026\""})
  void refusesATimeWithoutAZoneOrAsANumber(String value) {
    assertThatThrownBy(() -> json.readValue(value, Instant.class))
        .isInstanceOf(MismatchedInputException.class);
  }

  @Test
  void refusesAnUnknownField() {
    String typo = LINE.replace("\"quantity\"", "\"qty\"");
    assertThatThrownBy(() -> json.readValue(typo, Line.class))
        .isInstanceOf(UnrecognizedPropertyException.class)
        .hasMessageContaining("qty");
  }

  @Test
  void refusesARepeatedField() {
    String twice = LINE.replace("{", "{\"unitPrice\":\"1.0000\",");
    assertThatThrownBy(() -> json.readValue(twice, Line.class))
        .isInstanceOf(JacksonException.class)
        .hasMessageContaining("Duplicate Object property \"unitPrice\"");
  }

  @Test
  void refusesAnythingAfterTheValue() {
    assertThatThrownBy(() -> json.readValue(LINE + " {}", Line.class))
        .isInstanceOf(MismatchedInputException.class);
  }

  @Test
  void writesNegativeAndLargeAmountsWithoutExponents() {
    assertThat(json.writeValueAsString(Money.of("-12.5"))).isEqualTo("\"-12.5000\"");
    assertThat(json.writeValueAsString(new BigDecimal("1E+6"))).isEqualTo("\"1000000\"");
  }
}
