package com.devcity.retailos.platform.logging;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.pattern.ThrowableProxyConverter;
import ch.qos.logback.classic.spi.LoggingEvent;
import com.devcity.retailos.platform.web.LogFields;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.event.KeyValuePair;
import org.springframework.boot.logging.logback.StructuredLogEncoder;
import org.springframework.core.env.Environment;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** CORE-09: a log line is one JSON object with the request's fields, and secrets are masked. */
class JsonLogFormatterTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final LoggerContext context = new LoggerContext();
  private final Logger logger = context.getLogger("com.devcity.retailos.sales.SaleService");
  private JsonLogFormatter formatter;

  @BeforeEach
  void setUp() {
    ThrowableProxyConverter stackTraces = new ThrowableProxyConverter();
    stackTraces.setContext(context);
    stackTraces.start();
    formatter = new JsonLogFormatter(stackTraces);
  }

  @Test
  void writesOneJsonObjectPerLine() {
    LoggingEvent event = event(Level.INFO, "sale {} recorded", null, "s-1");
    event.setInstant(Instant.parse("2026-12-07T04:30:12.345678Z"));
    event.setThreadName("tomcat-handler-1");
    event.setMDCPropertyMap(
        Map.of(
            LogFields.REQUEST_ID, "r-1",
            LogFields.TRACE_ID, "4bf92f3577b34da6a3ce929d0e0e4736",
            LogFields.SPAN_ID, "00f067aa0ba902b7",
            LogFields.TENANT_ID, "0190a3b4-5c6d-7e8f-9a0b-1c2d3e4f5a6b",
            LogFields.APP_VERSION, "1.6.0"));

    String line = formatter.format(event);

    assertThat(line).endsWith("\n");
    assertThat(line.strip().lines()).hasSize(1);
    assertThat(fieldNames(JSON.readTree(line)))
        .containsExactly(
            "ts",
            "level",
            "msg",
            "requestId",
            "traceId",
            "spanId",
            "tenantId",
            "appVersion",
            "logger",
            "thread");
    JsonNode json = JSON.readTree(line);
    assertThat(json.get("ts").asString()).isEqualTo("2026-12-07T04:30:12.345678Z");
    assertThat(json.get("level").asString()).isEqualTo("INFO");
    assertThat(json.get("msg").asString()).isEqualTo("sale s-1 recorded");
    assertThat(json.get("requestId").asString()).isEqualTo("r-1");
    assertThat(json.get("traceId").asString()).isEqualTo("4bf92f3577b34da6a3ce929d0e0e4736");
    assertThat(json.get("logger").asString()).isEqualTo("com.devcity.retailos.sales.SaleService");
    assertThat(json.get("thread").asString()).isEqualTo("tomcat-handler-1");
  }

  @Test
  void springBootMakesItFromTheClassName() {
    context.putObject(Environment.class.getName(), new MockEnvironment());
    StructuredLogEncoder encoder = new StructuredLogEncoder();
    encoder.setContext(context);
    encoder.setFormat(JsonLogFormatter.class.getName());
    encoder.start();
    LoggingEvent event = event(Level.INFO, "started", null);
    event.setMDCPropertyMap(Map.of(LogFields.REQUEST_ID, "r-0"));

    String line = new String(encoder.encode(event), StandardCharsets.UTF_8);

    assertThat(JSON.readTree(line).get("requestId").asString()).isEqualTo("r-0");
    encoder.stop();
  }

  @Test
  void writesOnlyTheListedFields() {
    LoggingEvent event = event(Level.WARN, "sale rejected", null);
    Map<String, String> mdc = new LinkedHashMap<>();
    mdc.put("customerPhone", "0771234567");
    mdc.put(LogFields.REQUEST_ID, "r-2");
    mdc.put(LogFields.SALE_ID, "from-mdc");
    event.setMDCPropertyMap(mdc);
    event.addKeyValuePair(new KeyValuePair(LogFields.SALE_ID, "s-2"));
    event.addKeyValuePair(new KeyValuePair(LogFields.CODE, "SALE-003"));
    event.addKeyValuePair(new KeyValuePair("customerEmail", "a@example.com"));

    JsonNode json = JSON.readTree(formatter.format(event));

    assertThat(json.get("requestId").asString()).isEqualTo("r-2");
    assertThat(json.get("saleId").asString()).as("a key-value pair wins").isEqualTo("s-2");
    assertThat(json.get("code").asString()).isEqualTo("SALE-003");
    assertThat(json.has("customerPhone")).isFalse();
    assertThat(json.has("customerEmail")).isFalse();
    assertThat(json.toString()).doesNotContain("0771234567", "a@example.com");
  }

  @Test
  void masksTheMessage() {
    LoggingEvent event =
        event(Level.INFO, "receipt sent to {} and {}", null, "0771234567", "nimal@example.lk");
    event.setMDCPropertyMap(Map.of());

    JsonNode json = JSON.readTree(formatter.format(event));

    assertThat(json.get("msg").asString()).isEqualTo("receipt sent to ***567 and ***@example.lk");
  }

  @Test
  void writesTheErrorWithItsSecretsMasked() {
    Exception cause = new IllegalArgumentException("bad pin=1234");
    Exception failure = new IllegalStateException("login failed for 0771234567", cause);

    LoggingEvent event = event(Level.ERROR, "sign-in failed", failure);
    event.setMDCPropertyMap(Map.of());

    JsonNode json = JSON.readTree(formatter.format(event));

    JsonNode error = json.get("error");
    assertThat(error.get("type").asString()).isEqualTo("java.lang.IllegalStateException");
    assertThat(error.get("message").asString()).isEqualTo("login failed for ***567");
    assertThat(error.get("stack").asString())
        .contains(
            "java.lang.IllegalStateException: login failed for ***567",
            "at com.devcity.retailos.platform.logging.JsonLogFormatterTest",
            "Caused by: java.lang.IllegalArgumentException: bad pin=***")
        .doesNotContain("0771234567", "pin=1234");
  }

  @Test
  void leavesOutWhatTheLineDoesNotHave() {
    LoggingEvent event = event(Level.DEBUG, "no request", null);
    event.setThreadName("");
    event.setMDCPropertyMap(Map.of());

    JsonNode json = JSON.readTree(formatter.format(event));

    assertThat(fieldNames(json)).containsExactly("ts", "level", "msg", "logger");
  }

  /** A log event; the caller sets its MDC, which can only be set once. */
  private LoggingEvent event(Level level, String message, Throwable error, Object... args) {
    return new LoggingEvent(Logger.class.getName(), logger, level, message, error, args);
  }

  private static List<String> fieldNames(JsonNode json) {
    return json.properties().stream().map(Map.Entry::getKey).toList();
  }
}
