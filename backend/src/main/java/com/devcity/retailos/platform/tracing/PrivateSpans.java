package com.devcity.retailos.platform.tracing;

import com.devcity.retailos.platform.logging.LogMasking;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.AttributeType;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.trace.data.DelegatingSpanData;
import io.opentelemetry.sdk.trace.data.EventData;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.data.StatusData;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;

/**
 * What a span may carry when it leaves the server (OBS-02, ../Doc/security.html#data-protection: no
 * personal data in logs or traces). It wraps the OTLP exporter, so every span is cleaned on its way
 * out: every text attribute, on the span and on its events, is masked like a log line (a path one
 * segment at a time), a database error's row values are hidden ({@link LogMasking#maskOutgoing}),
 * and so is the error status's description, which is the exception's message. The trace id leads to
 * the same request's log lines, which say the rest.
 */
public final class PrivateSpans implements SpanExporter {

  private final SpanExporter exporter;

  public PrivateSpans(SpanExporter exporter) {
    this.exporter = exporter;
  }

  @Override
  public CompletableResultCode export(Collection<SpanData> spans) {
    return exporter.export(spans.stream().map(PrivateSpans::clean).toList());
  }

  @Override
  public CompletableResultCode flush() {
    return exporter.flush();
  }

  @Override
  public CompletableResultCode shutdown() {
    return exporter.shutdown();
  }

  /** The span with its text masked. */
  static SpanData clean(SpanData span) {
    Attributes attributes = mask(span.getAttributes());
    List<EventData> events =
        span.getEvents().stream()
            .map(event ->
                EventData.create(
                    event.getEpochNanos(),
                    event.getName(),
                    mask(event.getAttributes()),
                    event.getTotalAttributeCount()))
            .toList();
    StatusData status = span.getStatus();
    StatusData cleanStatus =
        StatusData.create(status.getStatusCode(), LogMasking.maskOutgoing(status.getDescription()));
    return new DelegatingSpanData(span) {
      @Override
      public Attributes getAttributes() {
        return attributes;
      }

      @Override
      public List<EventData> getEvents() {
        return events;
      }

      @Override
      public StatusData getStatus() {
        return cleanStatus;
      }
    };
  }

  @SuppressWarnings("unchecked")
  private static Attributes mask(Attributes attributes) {
    AttributesBuilder masked = Attributes.builder();
    attributes.forEach((key, value) -> {
      if (key.getType() == AttributeType.STRING && isPath(key.getKey())) {
        masked.put((AttributeKey<String>) key, maskPath((String) value));
      } else if (key.getType() == AttributeType.STRING) {
        masked.put((AttributeKey<String>) key, LogMasking.maskOutgoing((String) value));
      } else if (key.getType() == AttributeType.STRING_ARRAY) {
        masked.put(
            (AttributeKey<List<String>>) key,
            ((List<String>) value).stream().map(LogMasking::maskOutgoing).toList());
      } else {
        masked.put((AttributeKey<Object>) key, value);
      }
    });
    return masked.build();
  }

  /** A request's path, such as {@code http.url} (path only: the query string is never there). */
  private static boolean isPath(String key) {
    return key.endsWith("url") || key.endsWith(".path") || key.endsWith(".target");
  }

  /**
   * A path masked segment by segment: masking a log line leaves a number that follows a slash
   * alone, but here each segment stands alone, as in {@code /customers/0771234567}.
   */
  private static String maskPath(String path) {
    return Arrays.stream(path.split("/", -1))
        .map(LogMasking::maskOutgoing)
        .collect(Collectors.joining("/"));
  }
}
