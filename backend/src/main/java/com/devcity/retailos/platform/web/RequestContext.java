package com.devcity.retailos.platform.web;

import com.devcity.retailos.platform.id.Ids;
import io.micrometer.common.KeyValue;
import io.micrometer.observation.Observation;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.web.filter.ServerHttpObservationFilter;

/**
 * Who and what a request is about (CORE-08, ../Doc/security.html#request-context): read-only, built
 * only from checked headers and, once sign-in exists, the signed token; never from a URL or a body.
 *
 * <p>{@link RequestIdFilter} makes it for every request, and {@link #current()} gives it to any
 * code on the request's thread. Its fields are also in every log line written during the request
 * ({@link LogFields}). Tenant, user and branch are empty until the token is checked: the sign-in
 * filter (AUTN tasks) adds them with {@link #signedIn}.
 *
 * @param requestId from {@code X-Request-Id} if it is plain, or a new UUIDv7
 * @param traceId from {@code traceparent}, or a new trace
 * @param spanId this server's span of the trace, always new
 * @param appVersion from {@code X-App-Version} if it is a version number, e.g. {@code 1.6.0}
 * @param deviceId from {@code X-Device-Id} if it is a UUID; the token check makes sure it is the
 *     device the token belongs to
 * @param tenantId the shop, from the token
 * @param userId the signed-in user, from the token
 * @param branchId the branch the user works in, from the token
 */
public record RequestContext(
    String requestId,
    String traceId,
    String spanId,
    String appVersion,
    UUID deviceId,
    UUID tenantId,
    UUID userId,
    UUID branchId) {

  static final String ATTRIBUTE = RequestContext.class.getName();

  private static final ScopedValue<RequestContext> CURRENT = ScopedValue.newInstance();

  public RequestContext {
    Objects.requireNonNull(requestId, "requestId");
    Objects.requireNonNull(traceId, "traceId");
    Objects.requireNonNull(spanId, "spanId");
  }

  /** The context of the request this thread is serving; empty outside a request. */
  public static Optional<RequestContext> current() {
    return CURRENT.isBound() ? Optional.of(CURRENT.get()) : Optional.empty();
  }

  /** The context {@link RequestIdFilter} made for this request, or {@code null}. */
  public static RequestContext of(HttpServletRequest request) {
    return request.getAttribute(ATTRIBUTE) instanceof RequestContext context ? context : null;
  }

  /** The same request once the token is checked: who is calling, for which shop and branch. */
  public RequestContext signedIn(UUID tenantId, UUID userId, UUID branchId) {
    return new RequestContext(
        requestId, traceId, spanId, appVersion, deviceId, tenantId, userId, branchId);
  }

  /**
   * A context for work no request started, such as a scheduled job (CORE-13), for one shop or for
   * none ({@code tenantId} null). It gets its own request id, so its log lines can be found
   * together, and the trace and span open on the thread, such as the job's span for this shop
   * (OBS-02), or a new trace; there is no user, device or branch.
   */
  public static RequestContext forBackgroundWork(UUID tenantId) {
    TraceIds trace = TraceIds.currentOrNew();
    return new RequestContext(
        Ids.newId().toString(), trace.traceId(), trace.spanId(), null, null, tenantId, null, null);
  }

  /**
   * The context an event listener runs in (TNT-03): the event's shop, and no user, device or
   * branch. When the listener runs right after the publisher's commit, the request id and trace id
   * of the publisher are already in the thread's log fields (CORE-12), and the listener keeps them,
   * so one request id finds the request and everything it set off; a listener handed an event
   * later, after a restart or by the retry job, gets new ones.
   */
  public static RequestContext forListener(UUID tenantId) {
    String requestId = MDC.get(LogFields.REQUEST_ID);
    String traceId = MDC.get(LogFields.TRACE_ID);
    return new RequestContext(
        requestId != null ? requestId : Ids.newId().toString(),
        traceId != null ? traceId : TraceParent.newTraceId(),
        TraceParent.newSpanId(),
        null,
        null,
        tenantId,
        null,
        null);
  }

  /**
   * Runs work outside a request with this context and returns its result, as {@link #run} does; for
   * work that may throw any exception, such as an intercepted method call.
   */
  public <T, X extends Throwable> T call(ScopedValue.CallableOp<T, X> work) throws X {
    LogFields.Scope fields = LogFields.of(this);
    try {
      return ScopedValue.where(CURRENT, this).call(work);
    } finally {
      fields.close();
    }
  }

  /**
   * Runs work outside a request with this context: {@link #current()} returns it and the log fields
   * show it. Transactions started inside see its tenant. The previous context and log fields come
   * back afterwards.
   */
  public void run(Runnable work) {
    LogFields.Scope fields = LogFields.of(this);
    try {
      ScopedValue.where(CURRENT, this).run(work);
    } finally {
      fields.close();
    }
  }

  /**
   * Puts the request's ids on its server span (OBS-02), so a trace can be found by the request id
   * from a support ticket, or by shop or register. Ids only: never a name, e-mail or phone number.
   * The signed-in copy adds the shop and branch.
   */
  private void tagServerSpan(HttpServletRequest request) {
    ServerHttpObservationFilter.findObservationContext(request)
        .ifPresent(span -> {
          tag(span, LogFields.REQUEST_ID, requestId);
          tag(span, LogFields.APP_VERSION, appVersion);
          tag(span, LogFields.DEVICE_ID, deviceId);
          tag(span, LogFields.TENANT_ID, tenantId);
          tag(span, LogFields.BRANCH_ID, branchId);
        });
  }

  private static void tag(Observation.Context span, String name, Object value) {
    if (value != null) {
      span.addHighCardinalityKeyValue(KeyValue.of(name, value.toString()));
    }
  }

  /** Work that a servlet filter does with the context in place, usually {@code chain.doFilter}. */
  @FunctionalInterface
  public interface Work {
    void run() throws IOException, ServletException;
  }

  /**
   * Runs the rest of the request with this context: {@link #current()} returns it, the request
   * holds it, and the log fields show it. The previous context and log fields come back afterwards,
   * so a filter can run the chain with a {@link #signedIn} copy.
   */
  public void runFor(HttpServletRequest request, Work work) throws IOException, ServletException {
    Object previous = request.getAttribute(ATTRIBUTE);
    request.setAttribute(ATTRIBUTE, this);
    tagServerSpan(request);
    LogFields.Scope fields = LogFields.of(this);
    try {
      ScopedValue.where(CURRENT, this)
          .call(() -> {
            work.run();
            return null;
          });
    } catch (IOException | ServletException | RuntimeException e) {
      throw e;
    } catch (Exception e) {
      throw new ServletException(e);
    } finally {
      fields.close();
      // The outermost context stays on the request: the container's error page comes after it.
      if (previous != null) {
        request.setAttribute(ATTRIBUTE, previous);
      }
    }
  }
}
