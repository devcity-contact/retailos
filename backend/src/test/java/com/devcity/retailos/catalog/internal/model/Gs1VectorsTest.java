package com.devcity.retailos.catalog.internal.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * CATL-06, ADR-012: GS1 element strings and scale labels are read as {@code
 * shared/test-vectors/gs1.json} says, the cases the register's parser (REGC-04) passes too (F-101,
 * F-204, F-704, US-05, US-07).
 */
class Gs1VectorsTest {

  /** Tests run in {@code backend/}; the vectors are shared with the TypeScript side. */
  static final Path FILE = Path.of("..", "shared", "test-vectors", "gs1.json");

  static final JsonNode ROOT = read();

  static JsonNode read() {
    try {
      return JsonMapper.builder().build().readTree(Files.readString(FILE));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  static Stream<Arguments> cases(JsonNode list) {
    List<Arguments> cases = new ArrayList<>();
    list.forEach(item -> cases.add(Arguments.of(item.get("name").asString(), item)));
    assertThat(cases).isNotEmpty();
    return cases.stream();
  }

  static Stream<Arguments> gs1() {
    return cases(ROOT.get("gs1"));
  }

  static Stream<Arguments> weight() {
    return cases(ROOT.get("weight").get("cases"));
  }

  static Stream<String> isGs1() {
    return strings("isGs1");
  }

  static Stream<String> notGs1() {
    return strings("notGs1");
  }

  static Stream<String> strings(String section) {
    List<String> data = new ArrayList<>();
    ROOT.get(section).forEach(item -> data.add(item.asString()));
    assertThat(data).isNotEmpty();
    return data.stream();
  }

  static String text(JsonNode node, String field) {
    JsonNode value = node.get(field);
    return value == null || value.isNull() ? null : value.asString();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource
  void gs1(String name, JsonNode item) {
    JsonNode today = item.has("today") ? item.get("today") : ROOT.get("today");
    Gs1.Parsed parsed = Gs1.parse(item.get("data").asString(), LocalDate.parse(today.asString()));

    if (item.has("problem")) {
      assertThat(parsed.problem()).hasToString(item.get("problem").asString());
      return;
    }
    JsonNode expected = item.get("expected");
    Map<String, String> ais = new LinkedHashMap<>();
    expected.get("ais").properties().forEach(e -> ais.put(e.getKey(), e.getValue().asString()));
    assertThat(parsed.problem()).isNull();
    assertThat(parsed.ais()).containsExactlyEntriesOf(ais);
    assertThat(parsed.gtin()).isEqualTo(text(expected, "gtin"));
    assertThat(parsed.batch()).isEqualTo(text(expected, "batch"));
    assertThat(parsed.serial()).isEqualTo(text(expected, "serial"));
    String expiry = text(expected, "expiry");
    assertThat(parsed.expiry()).isEqualTo(expiry == null ? null : LocalDate.parse(expiry));
  }

  @ParameterizedTest
  @MethodSource
  void isGs1(String data) {
    assertThat(Gs1.isElementString(data)).isTrue();
  }

  @ParameterizedTest
  @MethodSource
  void notGs1(String data) {
    assertThat(Gs1.isElementString(data)).isFalse();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource
  void weight(String name, JsonNode item) {
    JsonNode format =
        item.has("format") ? item.get("format") : ROOT.get("weight").get("defaultFormat");
    ScaleLabel.Read read = ScaleLabel.read(item.get("code").asString(), layout(format));

    if (item.has("notWeight")) {
      assertThat(read).isNull();
      return;
    }
    assertThat(read).isNotNull();
    if (item.has("problem")) {
      assertThat(item.get("problem").asString()).isEqualTo("CHECK_DIGIT");
      assertThat(read.checkDigitOk()).isFalse();
      return;
    }
    JsonNode expected = item.get("expected");
    assertThat(read.checkDigitOk()).isTrue();
    assertThat(read.plu()).isEqualTo(expected.get("plu").asString());
    assertThat(read.kind()).hasToString(expected.get("kind").asString());
    assertThat(read.value().toPlainString()).isEqualTo(expected.get("value").asString());
  }

  static ScaleLabel.Layout layout(JsonNode format) {
    List<String> prefixes = new ArrayList<>();
    format.get("prefixes").forEach(p -> prefixes.add(p.asString()));
    return new ScaleLabel.Layout(
        prefixes,
        format.get("pluStart").asInt(),
        format.get("pluLength").asInt(),
        format.get("valueStart").asInt(),
        format.get("valueLength").asInt(),
        ScaleLabel.Kind.valueOf(format.get("kind").asString()),
        format.get("decimals").asInt());
  }

  @Test
  void theDefaultLayoutIsTheVectorsOne() {
    assertThat(ScaleLabel.Layout.DEFAULT)
        .isEqualTo(layout(ROOT.get("weight").get("defaultFormat")));
  }
}
