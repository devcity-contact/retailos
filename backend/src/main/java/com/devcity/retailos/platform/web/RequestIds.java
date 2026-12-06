package com.devcity.retailos.platform.web;

import jakarta.servlet.http.HttpServletRequest;
import java.util.regex.Pattern;

/**
 * Every request's id (CORE-04): the client's {@code X-Request-Id} or a new one. It is returned in
 * the {@code X-Request-Id} response header and in every error body, so a user can quote it in a
 * support ticket and support can find the request in the logs (../Doc/api.html#headers).
 */
public final class RequestIds {

  public static final String HEADER = "X-Request-Id";

  static final String ATTRIBUTE = RequestIds.class.getName();

  /** Short, plain ids only: anything else could forge log lines, so it gets a new id. */
  private static final Pattern ACCEPTED = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,63}");

  private RequestIds() {}

  /** The request's id, or {@code null} if {@link RequestIdFilter} didn't see this request. */
  public static String of(HttpServletRequest request) {
    return request.getAttribute(ATTRIBUTE) instanceof String id ? id : null;
  }

  static boolean isAcceptable(String id) {
    return id != null && ACCEPTED.matcher(id).matches();
  }
}
