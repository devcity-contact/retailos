/**
 * Tracing with OpenTelemetry (OBS-02, ../Doc/operations.html#tracing). Spring Boot starts a span
 * for every request, continuing the caller's {@code traceparent}, and one for every scheduled job
 * run; {@link com.devcity.retailos.platform.job.TenantJobRunner} adds one per shop. The request's
 * trace and span ids are the ones in its log lines ({@link
 * com.devcity.retailos.platform.web.RequestContext}). Spans leave the server over OTLP only when
 * {@code OTEL_EXPORTER_OTLP_ENDPOINT} is set, and only after {@link
 * com.devcity.retailos.platform.tracing.PrivateSpans} has masked their text.
 */
package com.devcity.retailos.platform.tracing;
