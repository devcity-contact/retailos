package com.devcity.retailos.platform.web;

import java.util.Map;
import java.util.UUID;
import org.slf4j.MDC;

/**
 * The request's fields in every log line written while it runs (CORE-08), through SLF4J's MDC. The
 * names are the ones the logs are searched by (../Doc/operations.html#observability): a support
 * ticket's request id, or a sale's trace id, finds every line. CORE-09 writes them as JSON.
 */
public final class LogFields {

  public static final String REQUEST_ID = "requestId";
  public static final String TRACE_ID = "traceId";
  public static final String SPAN_ID = "spanId";
  public static final String TENANT_ID = "tenantId";
  public static final String BRANCH_ID = "branchId";
  public static final String USER_ID = "userId";
  public static final String DEVICE_ID = "deviceId";
  public static final String APP_VERSION = "appVersion";

  private LogFields() {}

  /** Puts the context's fields in place until the scope is closed, then restores the old ones. */
  static Scope of(RequestContext context) {
    Map<String, String> previous = MDC.getCopyOfContextMap();
    put(REQUEST_ID, context.requestId());
    put(TRACE_ID, context.traceId());
    put(SPAN_ID, context.spanId());
    put(APP_VERSION, context.appVersion());
    put(DEVICE_ID, context.deviceId());
    put(TENANT_ID, context.tenantId());
    put(BRANCH_ID, context.branchId());
    put(USER_ID, context.userId());
    return new Scope(previous);
  }

  private static void put(String key, Object value) {
    if (value == null) {
      MDC.remove(key);
    } else {
      MDC.put(key, value instanceof UUID id ? id.toString() : value.toString());
    }
  }

  /** Restores the log fields that were there before. */
  static final class Scope implements AutoCloseable {

    private final Map<String, String> previous;

    private Scope(Map<String, String> previous) {
      this.previous = previous;
    }

    @Override
    public void close() {
      if (previous == null) {
        MDC.clear();
      } else {
        MDC.setContextMap(previous);
      }
    }
  }
}
