package com.devcity.retailos.platform.web;

import java.util.HexFormat;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A W3C {@code traceparent} header (CORE-08): {@code 00-<trace id>-<parent span id>-<flags>}. The
 * register makes one per sale, so its trace id follows the sale through the server's logs
 * (../Doc/operations.html#debug-sale). A header that isn't valid is ignored and the request starts
 * a new trace.
 *
 * @param traceId 32 lowercase hex digits, not all zero
 * @param parentId the caller's span: 16 lowercase hex digits, not all zero
 */
public record TraceParent(String traceId, String parentId) {

  public static final String HEADER = "traceparent";

  /**
   * Version, trace id, parent id and flags. Version {@code ff} is invalid; a later version may add
   * fields after the flags, which are ignored (W3C Trace Context, "versioning").
   */
  private static final Pattern FORMAT =
      Pattern.compile("([0-9a-f]{2})-([0-9a-f]{32})-([0-9a-f]{16})-[0-9a-f]{2}(-.*)?");

  private static final String ZERO_TRACE = "0".repeat(32);
  private static final String ZERO_SPAN = "0".repeat(16);

  /** The trace the caller started, or empty for a missing or invalid header. */
  public static Optional<TraceParent> parse(String header) {
    if (header == null || header.length() > 512) {
      return Optional.empty();
    }
    Matcher parts = FORMAT.matcher(header.strip());
    if (!parts.matches()) {
      return Optional.empty();
    }
    String version = parts.group(1);
    String traceId = parts.group(2);
    String parentId = parts.group(3);
    boolean valid =
        !version.equals("ff")
            && (!version.equals("00") || parts.group(4) == null)
            && !traceId.equals(ZERO_TRACE)
            && !parentId.equals(ZERO_SPAN);
    return valid ? Optional.of(new TraceParent(traceId, parentId)) : Optional.empty();
  }

  /** A new random trace id. */
  public static String newTraceId() {
    return randomHex(16, ZERO_TRACE);
  }

  /** A new random span id, e.g. this server's part of a trace. */
  public static String newSpanId() {
    return randomHex(8, ZERO_SPAN);
  }

  private static String randomHex(int bytes, String zero) {
    byte[] random = new byte[bytes];
    String hex;
    do {
      ThreadLocalRandom.current().nextBytes(random);
      hex = HexFormat.of().formatHex(random);
    } while (hex.equals(zero));
    return hex;
  }
}
