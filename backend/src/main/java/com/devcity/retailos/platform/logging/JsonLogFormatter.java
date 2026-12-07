package com.devcity.retailos.platform.logging;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.pattern.ThrowableProxyConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;
import com.devcity.retailos.platform.web.LogFields;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.event.KeyValuePair;
import org.springframework.boot.json.JsonWriter;
import org.springframework.boot.json.JsonWriter.Members;
import org.springframework.boot.logging.structured.JsonWriterStructuredLogFormatter;

/**
 * Writes each log line as one JSON object (CORE-09, ../Doc/operations.html#logging), chosen with
 * {@code logging.structured.format.console} in application.yml:
 *
 * <pre>{"ts":"2026-12-07T04:30:12.345678Z","level":"INFO","msg":"…","requestId":"…",
 * "traceId":"…","spanId":"…","logger":"…","thread":"…"}</pre>
 *
 * <ul>
 *   <li>{@code msg}, and the {@code error}'s message and stack trace, go through {@link
 *       LogMasking}: phone numbers, e-mails, tokens and PINs are masked.
 *   <li>The request's fields come from the MDC ({@link LogFields}) or from a key-value pair, e.g.
 *       {@code log.atWarn().addKeyValue(LogFields.SALE_ID, id)}. Only the names in {@link
 *       LogFields#NAMES} are written; any other MDC entry or key-value pair is left out.
 *   <li>{@code error} is there when the line has an exception: its {@code type}, {@code message}
 *       and {@code stack}.
 * </ul>
 */
public final class JsonLogFormatter extends JsonWriterStructuredLogFormatter<ILoggingEvent> {

  /**
   * Spring Boot makes the formatter and passes the parameters it supports.
   *
   * @param stackTraces Logback's stack trace text, as in a plain log line
   */
  public JsonLogFormatter(ThrowableProxyConverter stackTraces) {
    super(
        JsonWriter.<ILoggingEvent>of(members -> members(members, stackTraces)).withNewLineAtEnd());
  }

  private static void members(Members<ILoggingEvent> line, ThrowableProxyConverter stackTraces) {
    line.add("ts", ILoggingEvent::getInstant).whenNotNull().as(Instant::toString);
    line.add("level", ILoggingEvent::getLevel).as(Level::toString);
    line.add("msg", ILoggingEvent::getFormattedMessage).whenNotNull().as(LogMasking::mask);
    line.from(JsonLogFormatter::fields).usingPairs(Map::forEach);
    line.add("logger", ILoggingEvent::getLoggerName).whenHasLength();
    line.add("thread", ILoggingEvent::getThreadName).whenHasLength();
    line.add("error", event -> event)
        .whenNotNull(ILoggingEvent::getThrowableProxy)
        .usingMembers(error -> {
          error.add("type", event -> event.getThrowableProxy().getClassName());
          error
              .add("message", event -> event.getThrowableProxy().getMessage())
              .whenNotNull()
              .as(LogMasking::mask);
          error.add("stack", event -> LogMasking.mask(stackTraces.convert(event).strip()));
        });
  }

  /** The listed fields the line has, in the listed order; a key-value pair wins over the MDC. */
  private static Map<String, String> fields(ILoggingEvent event) {
    Map<String, String> mdc = event.getMDCPropertyMap();
    List<KeyValuePair> pairs = event.getKeyValuePairs();
    Map<String, String> fields = new LinkedHashMap<>();
    for (String name : LogFields.NAMES) {
      String value = mdc == null ? null : mdc.get(name);
      if (pairs != null) {
        for (KeyValuePair pair : pairs) {
          if (name.equals(pair.key) && pair.value != null) {
            value = pair.value.toString();
          }
        }
      }
      if (value != null && !value.isEmpty()) {
        fields.put(name, LogMasking.mask(value));
      }
    }
    return fields;
  }
}
