package com.devcity.retailos.platform.web;

import com.devcity.retailos.platform.id.Ids;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Filter 2 of the request pipeline (../Doc/security.html#request-pipeline): builds the request's
 * {@link RequestContext} from its headers and runs the rest of the request with it (CORE-04,
 * CORE-08).
 *
 * <ul>
 *   <li>{@code X-Request-Id}: kept if plain, otherwise a new UUIDv7; always returned.
 *   <li>{@code traceparent}: the caller's trace continues; otherwise a new trace starts. The trace
 *       and span are those of the server span OpenTelemetry started for the request (OBS-02), so
 *       they run after Spring's observation filter.
 *   <li>{@code X-App-Version}, {@code X-Device-Id}: kept only if they are a version number and a
 *       UUID. Header text that isn't, never reaches a log line.
 * </ul>
 *
 * It runs for error pages and async dispatches too, with the context the request already has.
 */
public class RequestIdFilter extends OncePerRequestFilter {

  public static final String APP_VERSION = "X-App-Version";
  public static final String DEVICE_ID = "X-Device-Id";

  /** {@code 1.6.0}, or with a pre-release or build part: {@code 1.7.0-rc.1}. */
  private static final Pattern VERSION =
      Pattern.compile("\\d{1,4}\\.\\d{1,4}\\.\\d{1,4}([-+][0-9A-Za-z.-]{1,24})?");

  private static final Pattern UUID_TEXT =
      Pattern.compile(
          "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    RequestContext existing = RequestContext.of(request);
    RequestContext context = existing != null ? existing : contextFrom(request);
    response.setHeader(RequestIds.HEADER, context.requestId());
    context.runFor(request, () -> chain.doFilter(request, response));
  }

  /** Runs for error pages too, so their response and log lines carry the same id. */
  @Override
  protected boolean shouldNotFilterErrorDispatch() {
    return false;
  }

  /** An async dispatch continues the same request, with the same context. */
  @Override
  protected boolean shouldNotFilterAsyncDispatch() {
    return false;
  }

  /** The server cleared the response for its error page: set the header and context again. */
  @Override
  protected void doFilterNestedErrorDispatch(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    RequestContext context = RequestContext.of(request);
    if (context == null) {
      chain.doFilter(request, response);
      return;
    }
    response.setHeader(RequestIds.HEADER, context.requestId());
    context.runFor(request, () -> chain.doFilter(request, response));
  }

  static RequestContext contextFrom(HttpServletRequest request) {
    String sentId = request.getHeader(RequestIds.HEADER);
    String requestId = RequestIds.isAcceptable(sentId) ? sentId : Ids.newId().toString();
    // The server span Spring started for this request, which already continues the caller's trace
    // (OBS-02). Without one (tracing off), the caller's trace id with a span of our own.
    TraceIds trace =
        TraceIds.current()
            .orElseGet(() ->
                new TraceIds(
                    TraceParent.parse(request.getHeader(TraceParent.HEADER))
                        .map(TraceParent::traceId)
                        .orElseGet(TraceParent::newTraceId),
                    TraceParent.newSpanId()));
    String version = request.getHeader(APP_VERSION);
    String device = request.getHeader(DEVICE_ID);
    return new RequestContext(
        requestId,
        trace.traceId(),
        trace.spanId(),
        version != null && VERSION.matcher(version).matches() ? version : null,
        device != null && UUID_TEXT.matcher(device).matches() ? UUID.fromString(device) : null,
        null,
        null,
        null);
  }
}
