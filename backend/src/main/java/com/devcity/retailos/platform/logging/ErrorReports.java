package com.devcity.retailos.platform.logging;

import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.error.InvalidRequestException;
import com.devcity.retailos.platform.web.LogFields;
import com.devcity.retailos.platform.web.RequestContext;
import io.sentry.Breadcrumb;
import io.sentry.Hint;
import io.sentry.SentryEvent;
import io.sentry.SentryOptions;
import io.sentry.protocol.Message;
import io.sentry.protocol.Request;
import io.sentry.protocol.SentryException;
import io.sentry.protocol.User;
import java.util.regex.Pattern;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.ErrorResponse;

/**
 * What error reports may carry (OBS-01, ../Doc/operations.html#errors, security.html: no personal
 * data in logs). Every event and breadcrumb goes through here before it leaves the server:
 *
 * <ul>
 *   <li>Only unexpected errors are reported: a refusal the caller caused (any 4xx, a failed
 *       permission or sign-in check) is dropped.
 *   <li>Text is masked like log lines ({@link LogMasking}), and a database error's row values
 *       ({@code Key (email)=(…)}, {@code Failing row contains (…)}) are hidden.
 *   <li>The request keeps its method and path only: no query string, headers, cookies or body.
 *   <li>People are ids: the user is only the signed-in id; the shop, request and device are tags.
 * </ul>
 */
public final class ErrorReports
    implements SentryOptions.BeforeSendCallback, SentryOptions.BeforeBreadcrumbCallback {

  /**
   * A database error's row values: {@code Key (col)=(value)} and {@code Failing row contains (…)}.
   */
  private static final Pattern ROW_VALUES =
      Pattern.compile("(?i)(\\)=|failing row contains )\\((?:[^()]|\\([^()]*\\))*\\)");

  @Override
  public SentryEvent execute(SentryEvent event, Hint hint) {
    if (causedByTheCaller(event.getThrowable())) {
      return null;
    }
    Message message = event.getMessage();
    if (message != null) {
      message.setFormatted(clean(message.getFormatted()));
      message.setMessage(clean(message.getMessage()));
      message.setParams(null);
    }
    if (event.getExceptions() != null) {
      for (SentryException exception : event.getExceptions()) {
        exception.setValue(clean(exception.getValue()));
      }
    }
    if (event.getBreadcrumbs() != null) {
      event
          .getBreadcrumbs()
          .forEach(breadcrumb -> breadcrumb.setMessage(clean(breadcrumb.getMessage())));
    }
    event.setRequest(pathOnly(event.getRequest()));
    event.setUser(null);
    RequestContext.current().ifPresent(context -> describe(event, context));
    return event;
  }

  @Override
  public Breadcrumb execute(Breadcrumb breadcrumb, Hint hint) {
    breadcrumb.setMessage(clean(breadcrumb.getMessage()));
    return breadcrumb;
  }

  /** The text masked like a log line, with a database error's row values hidden. */
  static String clean(String text) {
    if (text == null) {
      return null;
    }
    return LogMasking.mask(ROW_VALUES.matcher(text).replaceAll("$1(" + LogMasking.HIDDEN + ")"));
  }

  /** Whether the error is one the caller caused: a 4xx, or a refused sign-in or permission. */
  static boolean causedByTheCaller(Throwable error) {
    for (Throwable cause = error; cause != null; cause = cause.getCause()) {
      if (cause instanceof DomainException domain && domain.error().status().is4xxClientError()) {
        return true;
      }
      if (cause instanceof InvalidRequestException
          || cause instanceof AccessDeniedException
          || cause instanceof AuthenticationException) {
        return true;
      }
      if (cause instanceof ErrorResponse response && response.getStatusCode().is4xxClientError()) {
        return true;
      }
      if (cause.getCause() == cause) {
        break;
      }
    }
    return false;
  }

  private static Request pathOnly(Request request) {
    if (request == null) {
      return null;
    }
    Request kept = new Request();
    kept.setMethod(request.getMethod());
    String url = request.getUrl();
    if (url != null) {
      int query = url.indexOf('?');
      kept.setUrl(query < 0 ? url : url.substring(0, query));
    }
    return kept;
  }

  private static void describe(SentryEvent event, RequestContext context) {
    tag(event, LogFields.REQUEST_ID, context.requestId());
    tag(event, LogFields.TENANT_ID, context.tenantId());
    tag(event, LogFields.BRANCH_ID, context.branchId());
    tag(event, LogFields.DEVICE_ID, context.deviceId());
    tag(event, LogFields.APP_VERSION, context.appVersion());
    if (context.userId() != null) {
      User user = new User();
      user.setId(context.userId().toString());
      event.setUser(user);
    }
  }

  private static void tag(SentryEvent event, String name, Object value) {
    if (value != null) {
      event.setTag(name, value.toString());
    }
  }
}
