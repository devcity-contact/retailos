package com.devcity.retailos.platform.tracing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.devcity.retailos.platform.error.ProblemMvc;
import com.devcity.retailos.platform.web.RequestContext;
import com.devcity.retailos.platform.web.RequestIdFilter;
import com.devcity.retailos.platform.web.RequestIds;
import com.devcity.retailos.platform.web.TraceParent;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import jakarta.servlet.Filter;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.micrometer.observation.autoconfigure.ObservationAutoConfiguration;
import org.springframework.boot.micrometer.tracing.autoconfigure.MicrometerTracingAutoConfiguration;
import org.springframework.boot.micrometer.tracing.opentelemetry.autoconfigure.OpenTelemetryTracingAutoConfiguration;
import org.springframework.boot.opentelemetry.autoconfigure.OpenTelemetrySdkAutoConfiguration;
import org.springframework.boot.test.context.assertj.AssertableWebApplicationContext;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.webmvc.autoconfigure.WebMvcObservationAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * OBS-02 with Spring Boot's real tracing set-up and the application's settings: a request gets a
 * server span that continues the caller's {@code traceparent}, its log fields carry that span's
 * ids, the span carries the request id, and it leaves cleaned.
 */
class RequestTracingTest {

  static final String CALLER_TRACE = "4bf92f3577b34da6a3ce929d0e0e4736";
  static final String CALLER_SPAN = "00f067aa0ba902b7";
  static final String TRACEPARENT = "00-" + CALLER_TRACE + "-" + CALLER_SPAN + "-01";

  @RestController
  static class ProbeController {

    @GetMapping("/test/trace/{phone}")
    Map<String, String> trace(@PathVariable String phone) {
      RequestContext context = RequestContext.current().orElseThrow();
      return Map.of("traceId", context.traceId(), "spanId", context.spanId());
    }

    @GetMapping("/test/fail")
    Map<String, String> fail() {
      throw new IllegalStateException("Key (email)=(sachini@example.lk) already exists");
    }
  }

  /**
   * Its exporter bean is wrapped in PrivateSpans like any other, so the test keeps its own handle.
   */
  @Configuration(proxyBeanMethods = false)
  static class Collecting {
    final CollectedSpans exported = new CollectedSpans();

    @Bean
    CollectedSpans collectedSpans() {
      return exported;
    }
  }

  final WebApplicationContextRunner runner =
      ProblemMvc.runner(ProbeController.class)
          .withConfiguration(
              AutoConfigurations.of(
                  ObservationAutoConfiguration.class,
                  MicrometerTracingAutoConfiguration.class,
                  OpenTelemetrySdkAutoConfiguration.class,
                  OpenTelemetryTracingAutoConfiguration.class,
                  WebMvcObservationAutoConfiguration.class))
          .withUserConfiguration(TracingConfiguration.class, Collecting.class);

  record Result(MockHttpServletResponse response, SpanData span) {}

  /** Sends the request through Spring's observation filter, then ours, and waits for its span. */
  Result send(RequestBuilder request) {
    Result[] result = new Result[1];
    runner.run(context -> {
      assertThat(context).hasNotFailed();
      MockMvc mvc =
          MockMvcBuilders.webAppContextSetup(context)
              .addFilters(observationFilter(context), new RequestIdFilter())
              .build();
      MockHttpServletResponse response = mvc.perform(request).andReturn().getResponse();
      context.getBean(SdkTracerProvider.class).forceFlush().join(5, TimeUnit.SECONDS);
      SpanData server =
          context.getBean(Collecting.class).exported.spans().stream()
              .filter(span -> span.getKind() == SpanKind.SERVER)
              .findFirst()
              .orElseThrow();
      result[0] = new Result(response, server);
    });
    return result[0];
  }

  @SuppressWarnings("unchecked")
  static Filter observationFilter(AssertableWebApplicationContext context) {
    return context.getBeansOfType(FilterRegistrationBean.class).values().stream()
        .map(registration -> registration.getFilter())
        .filter(filter -> filter.getClass().getSimpleName().equals("ServerHttpObservationFilter"))
        .findFirst()
        .orElseThrow();
  }

  static String attribute(SpanData span, String name) {
    return span.getAttributes().get(AttributeKey.stringKey(name));
  }

  @Test
  void continuesTheCallersTrace() {
    Result result = send(get("/test/trace/x").header(TraceParent.HEADER, TRACEPARENT));

    assertThat(result.span().getTraceId()).isEqualTo(CALLER_TRACE);
    assertThat(result.span().getParentSpanId()).isEqualTo(CALLER_SPAN);
  }

  @Test
  void theRequestsLogFieldsAreItsSpan() {
    Result result = send(get("/test/trace/x").header(TraceParent.HEADER, TRACEPARENT));
    JsonNode seen = ProblemMvc.body(result.response());

    assertThat(seen.get("traceId").asString()).isEqualTo(result.span().getTraceId());
    assertThat(seen.get("spanId").asString()).isEqualTo(result.span().getSpanId());
  }

  @Test
  void withoutATraceparentTheRequestStartsATrace() {
    Result result = send(get("/test/trace/x"));
    JsonNode seen = ProblemMvc.body(result.response());

    assertThat(result.span().getParentSpanContext().isValid()).isFalse();
    assertThat(seen.get("traceId").asString()).isEqualTo(result.span().getTraceId());
  }

  @Test
  void theSpanCarriesTheRequestId() {
    Result result = send(get("/test/trace/x").header(RequestIds.HEADER, "ticket-42"));

    assertThat(attribute(result.span(), "requestId")).isEqualTo("ticket-42");
  }

  @Test
  void aCallersB3HeadersAreIgnored() {
    Result result =
        send(
            get("/test/trace/x")
                .header("X-B3-TraceId", CALLER_TRACE)
                .header("X-B3-SpanId", CALLER_SPAN)
                .header("X-B3-Sampled", "1"));

    assertThat(result.span().getTraceId()).isNotEqualTo(CALLER_TRACE);
  }

  @Test
  void theSpanLeavesWithItsTextMasked() {
    Result result = send(get("/test/trace/0771234567?pin=1234"));
    String url = attribute(result.span(), "http.url");

    assertThat(url).isEqualTo("/test/trace/***567");
    assertThat(result.span().getAttributes().asMap().values().toString())
        .doesNotContain("0771234567", "1234");
  }

  @Test
  void anUnexpectedErrorMarksTheSpanWithoutItsPersonalData() {
    Result result = send(get("/test/fail"));

    assertThat(result.response().getStatus()).isEqualTo(500);
    assertThat(result.span().getStatus().getStatusCode()).isEqualTo(StatusCode.ERROR);
    assertThat(result.span().toString()).doesNotContain("sachini");
    assertThat(result.span().getEvents())
        .anySatisfy(event -> assertThat(event.getName()).isEqualTo("exception"));
  }
}
