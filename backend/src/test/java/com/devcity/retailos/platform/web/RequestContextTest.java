package com.devcity.retailos.platform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.devcity.retailos.platform.error.ProblemMvc;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * CORE-08: every request gets a context from its checked headers, which code reaches through {@link
 * RequestContext#current()} and every log line carries through the MDC.
 */
class RequestContextTest {

  static final String TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
  static final String DEVICE = "0193f6c2-0000-7000-8000-00000000d001";

  /** Reports what the code in a controller sees: the context and the log fields. */
  @RestController
  static class ProbeController {

    @GetMapping("/test/context")
    Map<String, Object> context() {
      Map<String, Object> seen = new LinkedHashMap<>();
      RequestContext context = RequestContext.current().orElseThrow();
      seen.put("requestId", context.requestId());
      seen.put("traceId", context.traceId());
      seen.put("spanId", context.spanId());
      seen.put("appVersion", String.valueOf(context.appVersion()));
      seen.put("deviceId", String.valueOf(context.deviceId()));
      seen.put("tenantId", String.valueOf(context.tenantId()));
      seen.put("log", MDC.getCopyOfContextMap());
      return seen;
    }
  }

  final WebApplicationContextRunner runner = ProblemMvc.runner(ProbeController.class);

  JsonNode seen(RequestBuilder request) {
    JsonNode[] body = new JsonNode[1];
    ProblemMvc.call(
        runner,
        request,
        response -> {
          assertThat(response.getStatus()).isEqualTo(200);
          body[0] = ProblemMvc.body(response);
          assertThat(response.getHeader(RequestIds.HEADER))
              .isEqualTo(body[0].get("requestId").asString());
        });
    return body[0];
  }

  @Test
  void readsTheCheckedHeaders() {
    JsonNode seen =
        seen(
            get("/test/context")
                .header(RequestIds.HEADER, "ticket-42")
                .header(TraceParent.HEADER, TRACEPARENT)
                .header(RequestIdFilter.APP_VERSION, "1.6.0")
                .header(RequestIdFilter.DEVICE_ID, DEVICE));

    assertThat(seen.get("requestId").asString()).isEqualTo("ticket-42");
    assertThat(seen.get("traceId").asString()).isEqualTo("4bf92f3577b34da6a3ce929d0e0e4736");
    assertThat(seen.get("spanId").asString())
        .matches("[0-9a-f]{16}")
        .isNotEqualTo("00f067aa0ba902b7");
    assertThat(seen.get("appVersion").asString()).isEqualTo("1.6.0");
    assertThat(seen.get("deviceId").asString()).isEqualTo(DEVICE);
    assertThat(seen.get("tenantId").asString()).isEqualTo("null");
  }

  @Test
  void everyLogLineCarriesTheSameFields() {
    JsonNode seen =
        seen(
            get("/test/context")
                .header(TraceParent.HEADER, TRACEPARENT)
                .header(RequestIdFilter.APP_VERSION, "1.7.0-rc.1")
                .header(RequestIdFilter.DEVICE_ID, DEVICE));
    JsonNode log = seen.get("log");

    assertThat(log.get(LogFields.REQUEST_ID).asString())
        .isEqualTo(seen.get("requestId").asString());
    assertThat(log.get(LogFields.TRACE_ID).asString())
        .isEqualTo("4bf92f3577b34da6a3ce929d0e0e4736");
    assertThat(log.get(LogFields.SPAN_ID).asString()).isEqualTo(seen.get("spanId").asString());
    assertThat(log.get(LogFields.APP_VERSION).asString()).isEqualTo("1.7.0-rc.1");
    assertThat(log.get(LogFields.DEVICE_ID).asString()).isEqualTo(DEVICE);
    assertThat(log.has(LogFields.TENANT_ID)).isFalse();
  }

  @Test
  void headersThatAreNotWhatTheySayAreLeftOut() {
    JsonNode seen =
        seen(
            get("/test/context")
                .header(TraceParent.HEADER, "00-not-a-trace")
                .header(RequestIdFilter.APP_VERSION, "1.6.0 level=ERROR msg=forged")
                .header(RequestIdFilter.DEVICE_ID, "register-2"));

    assertThat(seen.get("traceId").asString())
        .matches("[0-9a-f]{32}")
        .isNotEqualTo("4bf92f3577b34da6a3ce929d0e0e4736");
    assertThat(seen.get("appVersion").asString()).isEqualTo("null");
    assertThat(seen.get("deviceId").asString()).isEqualTo("null");
    assertThat(seen.get("log").has(LogFields.APP_VERSION)).isFalse();
  }

  @Test
  void eachRequestStartsItsOwnTraceWithoutATraceparent() {
    String first = seen(get("/test/context")).get("traceId").asString();
    String second = seen(get("/test/context")).get("traceId").asString();

    assertThat(first).isNotEqualTo(second);
  }

  @Test
  void nothingIsLeftBehindAfterTheRequest() {
    seen(get("/test/context").header(RequestIds.HEADER, "ticket-43"));

    assertThat(RequestContext.current()).isEmpty();
    assertThat(MDC.get(LogFields.REQUEST_ID)).isNull();
  }

  @Test
  void aSignedInCopyAddsTenantUserAndBranchAndRestoresTheRequestAfterwards() throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest();
    RequestContext context = RequestIdFilter.contextFrom(request);
    UUID tenant = UUID.fromString("0193f6c2-0000-7000-8000-0000000000a1");
    UUID user = UUID.fromString("0193f6c2-0000-7000-8000-0000000000b1");
    UUID branch = UUID.fromString("0193f6c2-0000-7000-8000-0000000000c1");

    context.runFor(
        request,
        () -> {
          RequestContext signedIn = context.signedIn(tenant, user, branch);
          signedIn.runFor(
              request,
              () -> {
                assertThat(RequestContext.current()).contains(signedIn);
                assertThat(RequestContext.of(request)).isEqualTo(signedIn);
                assertThat(MDC.get(LogFields.TENANT_ID)).isEqualTo(tenant.toString());
                assertThat(MDC.get(LogFields.USER_ID)).isEqualTo(user.toString());
                assertThat(MDC.get(LogFields.BRANCH_ID)).isEqualTo(branch.toString());
                assertThat(MDC.get(LogFields.REQUEST_ID)).isEqualTo(context.requestId());
              });
          assertThat(RequestContext.current()).contains(context);
          assertThat(RequestContext.of(request)).isEqualTo(context);
          assertThat(MDC.get(LogFields.TENANT_ID)).isNull();
        });

    assertThat(MDC.getCopyOfContextMap()).isNullOrEmpty();
  }
}
