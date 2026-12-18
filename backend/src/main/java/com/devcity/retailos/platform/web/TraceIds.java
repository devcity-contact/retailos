package com.devcity.retailos.platform.web;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import java.util.Optional;

/**
 * The trace and span a piece of work belongs to (CORE-08, OBS-02): the ids in its log lines and in
 * the span sent to the tracing backend, so one trace id finds both.
 *
 * @param traceId 32 lowercase hex digits
 * @param spanId 16 lowercase hex digits
 */
record TraceIds(String traceId, String spanId) {

  /**
   * The span OpenTelemetry has open on this thread: a request's server span, which continues the
   * caller's {@code traceparent}, or a scheduled job's. Empty outside one, or with tracing off.
   */
  static Optional<TraceIds> current() {
    SpanContext span = Span.current().getSpanContext();
    return span.isValid()
        ? Optional.of(new TraceIds(span.getTraceId(), span.getSpanId()))
        : Optional.empty();
  }

  /** The current span's ids, or else a new trace that no span records. */
  static TraceIds currentOrNew() {
    return current()
        .orElseGet(() -> new TraceIds(TraceParent.newTraceId(), TraceParent.newSpanId()));
  }
}
