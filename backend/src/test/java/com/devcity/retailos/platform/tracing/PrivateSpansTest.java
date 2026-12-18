package com.devcity.retailos.platform.tracing;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.EventData;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * OBS-02: a span leaves the server with its text masked like a log line (security.html: no personal
 * data in logs or traces), and everything else as it was.
 */
class PrivateSpansTest {

  final CollectedSpans exported = new CollectedSpans();

  SpanData export(java.util.function.Consumer<Span> fill) {
    try (SdkTracerProvider tracing =
        SdkTracerProvider.builder()
            .addSpanProcessor(SimpleSpanProcessor.create(new PrivateSpans(exported)))
            .build()) {
      Span span = tracing.get("test").spanBuilder("http get /api/v1/customers").startSpan();
      fill.accept(span);
      span.end();
    }
    return exported.spans().getFirst();
  }

  @Test
  void masksTextAttributes() {
    SpanData span =
        export(s ->
            s.setAttribute("http.url", "/api/v1/customers/0771234567")
                .setAttribute(AttributeKey.stringArrayKey("to"), List.of("sachini@example.lk"))
                .setAttribute("http.status_code", 200L)
                .setAttribute("requestId", "0193f6c2-0000-7000-8000-000000000001"));

    assertThat(span.getAttributes().get(AttributeKey.stringKey("http.url")))
        .isEqualTo("/api/v1/customers/***567");
    assertThat(span.getAttributes().get(AttributeKey.stringArrayKey("to")))
        .containsExactly("***@example.lk");
    assertThat(span.getAttributes().get(AttributeKey.longKey("http.status_code"))).isEqualTo(200L);
    assertThat(span.getAttributes().get(AttributeKey.stringKey("requestId")))
        .isEqualTo("0193f6c2-0000-7000-8000-000000000001");
  }

  @Test
  void masksTheErrorItCarries() {
    var error =
        new IllegalStateException(
            "duplicate key: Key (email)=(sachini@example.lk) already exists, pin=1234");
    SpanData span =
        export(s -> s.recordException(error).setStatus(StatusCode.ERROR, error.getMessage()));

    assertThat(span.getStatus().getStatusCode()).isEqualTo(StatusCode.ERROR);
    assertThat(span.getStatus().getDescription())
        .doesNotContain("sachini", "1234")
        .contains("Key (email)=(***)");
    EventData exception = span.getEvents().getFirst();
    assertThat(exception.getName()).isEqualTo("exception");
    assertThat(exception.getAttributes().get(AttributeKey.stringKey("exception.type")))
        .isEqualTo(IllegalStateException.class.getName());
    assertThat(exception.getAttributes().get(AttributeKey.stringKey("exception.message")))
        .doesNotContain("sachini", "1234");
    assertThat(exception.getAttributes().get(AttributeKey.stringKey("exception.stacktrace")))
        .doesNotContain("sachini", "1234")
        .contains("PrivateSpansTest");
  }

  @Test
  void keepsTheSpansIdentity() {
    SpanData span = export(s -> {});

    assertThat(span.getName()).isEqualTo("http get /api/v1/customers");
    assertThat(span.getTraceId()).matches("[0-9a-f]{32}");
    assertThat(span.getSpanId()).matches("[0-9a-f]{16}");
    assertThat(span.getStatus().getStatusCode()).isEqualTo(StatusCode.UNSET);
  }
}
