package com.devcity.retailos.platform.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** CORE-08: a W3C traceparent continues the caller's trace; anything else starts a new one. */
class TraceParentTest {

  static final String EXAMPLE = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

  @Test
  void readsTheTraceAndTheCallersSpan() {
    assertThat(TraceParent.parse(EXAMPLE))
        .contains(new TraceParent("4bf92f3577b34da6a3ce929d0e0e4736", "00f067aa0ba902b7"));
  }

  @Test
  void aLaterVersionMayAddFields() {
    assertThat(TraceParent.parse("01-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01-extra"))
        .map(TraceParent::traceId)
        .contains("4bf92f3577b34da6a3ce929d0e0e4736");
  }

  @ParameterizedTest(name = "[{0}]")
  @ValueSource(
      strings = {
        "",
        "not a trace",
        "00-4BF92F3577B34DA6A3CE929D0E0E4736-00f067aa0ba902b7-01",
        "00-00000000000000000000000000000000-00f067aa0ba902b7-01",
        "00-4bf92f3577b34da6a3ce929d0e0e4736-0000000000000000-01",
        "ff-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
        "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01-extra",
        "00-4bf92f3577b34da6a3ce929d0e0e473-00f067aa0ba902b7-01",
        "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7"
      })
  void ignoresAHeaderThatIsNotATraceparent(String header) {
    assertThat(TraceParent.parse(header)).isEmpty();
  }

  @Test
  void ignoresAnOverlongHeader() {
    assertThat(TraceParent.parse(EXAMPLE + "-" + "a".repeat(600))).isEmpty();
  }

  @Test
  void makesNewIdsInTheW3cFormat() {
    String trace = TraceParent.newTraceId();
    String span = TraceParent.newSpanId();

    assertThat(trace).matches("[0-9a-f]{32}").isNotEqualTo(TraceParent.newTraceId());
    assertThat(span).matches("[0-9a-f]{16}");
    assertThat(TraceParent.parse("00-" + trace + "-" + span + "-01")).isPresent();
  }
}
