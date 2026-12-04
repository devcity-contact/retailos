package com.devcity.retailos.platform.money;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.params.provider.Arguments;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads {@code shared/test-vectors/rounding.json}, the rounding cases the register's tests read too
 * (ADR-012), so both sides round money and quantities the same way.
 */
final class RoundingVectors {

  /** Tests run in {@code backend/}; the vectors are shared with the TypeScript side. */
  static final Path FILE = Path.of("..", "shared", "test-vectors", "rounding.json");

  private RoundingVectors() {}

  /** One argument list per case in {@code section}, the named fields in order, as strings. */
  static Stream<Arguments> cases(String section, String... fields) {
    JsonNode root;
    try {
      root = JsonMapper.builder().build().readTree(Files.readString(FILE));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    List<Arguments> cases = new ArrayList<>();
    for (JsonNode item : root.get(section)) {
      Object[] values = new Object[fields.length];
      for (int i = 0; i < fields.length; i++) {
        values[i] = item.get(fields[i]).asString();
      }
      cases.add(Arguments.of(values));
    }
    if (cases.isEmpty()) {
      throw new IllegalStateException("No cases in section " + section + " of " + FILE);
    }
    return cases.stream();
  }
}
