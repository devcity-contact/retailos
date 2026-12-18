package com.devcity.retailos.platform.logging;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.platform.error.CommonError;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.web.RequestContext;
import io.sentry.Breadcrumb;
import io.sentry.Hint;
import io.sentry.SentryEvent;
import io.sentry.protocol.Message;
import io.sentry.protocol.Request;
import io.sentry.protocol.SentryException;
import io.sentry.protocol.User;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.server.ResponseStatusException;

/** Error reports carry no personal data and only unexpected errors (OBS-01). */
class ErrorReportsTest {

  final ErrorReports reports = new ErrorReports();

  @Test
  void refusalsTheCallerCausedAreNotReported() {
    assertThat(reports.execute(event(new DomainException(CommonError.NOT_FOUND)), new Hint()))
        .isNull();
    assertThat(reports.execute(event(new AccessDeniedException("no")), new Hint())).isNull();
    assertThat(
            reports.execute(
                event(new ResponseStatusException(HttpStatus.METHOD_NOT_ALLOWED)), new Hint()))
        .isNull();
    assertThat(
            reports.execute(
                event(
                    new IllegalStateException("wrapped", new DomainException(CommonError.CHANGED))),
                new Hint()))
        .as("a 4xx anywhere in the causes")
        .isNull();
  }

  @Test
  void unexpectedErrorsAreReported() {
    assertThat(reports.execute(event(new IllegalStateException("bug")), new Hint())).isNotNull();
    assertThat(
            reports.execute(
                event(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE)), new Hint()))
        .isNotNull();
  }

  @Test
  void textIsMaskedAndADatabaseErrorsRowValuesHidden() {
    SentryEvent event =
        event(
            new DataIntegrityViolationException(
                "duplicate key value violates unique constraint: Key (email)=(nimali@example.com)"
                    + " already exists"));
    SentryException exception = new SentryException();
    exception.setValue(
        "Failing row contains (1, Nimali Perera, 0771234567). Bearer eyJhbGciOiJ.eyJzdWIi.sig");
    event.setExceptions(List.of(exception));
    Message message = new Message();
    message.setFormatted("Sign-in for nimali@example.com with pin=1234 failed");
    message.setMessage("Sign-in for {} failed");
    message.setParams(List.of("nimali@example.com"));
    event.setMessage(message);
    Breadcrumb crumb = new Breadcrumb("Called +94 77 123 4567");
    event.addBreadcrumb(crumb);

    SentryEvent sent = reports.execute(event, new Hint());

    assertThat(sent.getExceptions().getFirst().getValue())
        .isEqualTo("Failing row contains (***). Bearer ***")
        .doesNotContain("Nimali");
    assertThat(sent.getMessage().getFormatted()).doesNotContain("nimali@").doesNotContain("1234");
    assertThat(sent.getMessage().getParams()).isNull();
    assertThat(sent.getBreadcrumbs().getFirst().getMessage()).isEqualTo("Called ***567");
    assertThat(ErrorReports.clean("Key (email)=(nimali@example.com) already exists"))
        .isEqualTo("Key (email)=(***) already exists");
  }

  @Test
  void theRequestKeepsOnlyItsMethodAndPath() {
    SentryEvent event = event(new IllegalStateException("bug"));
    Request request = new Request();
    request.setMethod("POST");
    request.setUrl("https://api.example.com/api/v1/users?email=nimali@example.com");
    request.setQueryString("email=nimali@example.com");
    request.setHeaders(Map.of("Authorization", "Bearer abc", "Cookie", "refresh=xyz"));
    request.setCookies("refresh=xyz");
    request.setData(Map.of("password", "secret"));
    event.setRequest(request);
    User user = new User();
    user.setEmail("nimali@example.com");
    user.setIpAddress("203.0.113.9");
    event.setUser(user);

    SentryEvent sent = reports.execute(event, new Hint());

    assertThat(sent.getRequest().getMethod()).isEqualTo("POST");
    assertThat(sent.getRequest().getUrl()).isEqualTo("https://api.example.com/api/v1/users");
    assertThat(sent.getRequest().getQueryString()).isNull();
    assertThat(sent.getRequest().getHeaders()).isNull();
    assertThat(sent.getRequest().getCookies()).isNull();
    assertThat(sent.getRequest().getData()).isNull();
    assertThat(sent.getUser()).as("no one signed in: no user at all").isNull();
  }

  @Test
  void theShopRequestAndPersonAreIds() {
    UUID tenant = UUID.randomUUID();
    UUID user = UUID.randomUUID();
    SentryEvent sent =
        RequestContext.forBackgroundWork(tenant)
            .signedIn(tenant, user, null)
            .call(() -> reports.execute(event(new IllegalStateException("bug")), new Hint()));

    assertThat(sent.getTags()).containsEntry("tenantId", tenant.toString());
    assertThat(sent.getTags()).containsKey("requestId");
    assertThat(sent.getUser().getId()).isEqualTo(user.toString());
    assertThat(sent.getUser().getEmail()).isNull();
    assertThat(sent.getUser().getIpAddress()).isNull();
  }

  @Test
  void breadcrumbsAreMaskedToo() {
    Breadcrumb crumb = new Breadcrumb("Invitation sent to nimali@example.com");

    assertThat(reports.execute(crumb, new Hint()).getMessage())
        .isEqualTo("Invitation sent to ***@example.com");
  }

  static SentryEvent event(Throwable error) {
    return new SentryEvent(error);
  }
}
