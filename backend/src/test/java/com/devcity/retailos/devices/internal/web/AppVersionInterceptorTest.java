package com.devcity.retailos.devices.internal.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.devcity.retailos.devices.DevicesError;
import com.devcity.retailos.devices.internal.service.AppVersionPolicy;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.web.RequestIdFilter;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * DEVC-05: which requests the minimum app version refuses. Over HTTP, with the problem it answers,
 * in AppVersionIT.
 */
class AppVersionInterceptorTest {

  final AppVersionInterceptor check = new AppVersionInterceptor(new AppVersionPolicy("1.6.0"));

  @ParameterizedTest(name = "{0} {1} at {2}: refused {3}")
  @CsvSource({
    "GET,  /sync/v1/pull,                 1.5.9,      true",
    "POST, /api/v1/auth/pin,              1.5.9,      true",
    "POST, /api/v1/auth/pin,              1.6.0-rc.1, true",
    "POST, /api/v1/auth/pin,              1.6.0,      false",
    "POST, /api/v1/auth/pin,              1.7.0,      false",
    // A too-old register may still get its token, push its sales and send its heartbeat.
    "POST, /api/v1/devices/abc/token,     1.0.0,      false",
    "POST, /sync/v1/push,                 1.0.0,      false",
    "POST, /sync/v1/heartbeat,            1.0.0,      false",
    "GET,  /sync/v1/push,                 1.0.0,      true",
  })
  void aRegisterBelowTheMinimumIsRefusedExceptToHandInItsSales(
      String method, String path, String version, boolean refused) {
    MockHttpServletRequest request = new MockHttpServletRequest(method, path);
    request.addHeader("X-App-Version", version);
    request.addHeader("X-Device-Id", UUID.randomUUID().toString());

    assertThat(refusal(check, request) != null).isEqualTo(refused);
  }

  @Test
  void theRefusalNamesBothVersions() {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/auth/pin");
    request.addHeader("X-App-Version", "1.5.9+b.3");
    request.addHeader("X-Device-Id", UUID.randomUUID().toString());

    DomainException refusal = refusal(check, request);

    assertThat(refusal.error()).isEqualTo(DevicesError.APP_TOO_OLD);
    assertThat(refusal.args()).containsExactly("1.5.9", "1.6.0");
  }

  @Test
  void enrollingIsARegistersRequestTooBeforeItHasADevice() {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/devices/enroll");
    request.addHeader("X-App-Version", "1.5.0");

    assertThat(refusal(check, request)).isNotNull();
  }

  @Test
  void theAdminAppAndRequestsWithoutAVersionAreNeverRefused() {
    MockHttpServletRequest admin = new MockHttpServletRequest("GET", "/api/v1/roles");
    admin.addHeader("X-App-Version", "0.1.0");
    MockHttpServletRequest unknown = new MockHttpServletRequest("POST", "/api/v1/auth/pin");
    unknown.addHeader("X-Device-Id", UUID.randomUUID().toString());
    unknown.addHeader("X-App-Version", "old");

    assertThat(refusal(check, admin)).isNull();
    assertThat(refusal(check, unknown)).isNull();
  }

  @Test
  void withNoMinimumNothingIsRefused() {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/auth/pin");
    request.addHeader("X-App-Version", "0.0.1");
    request.addHeader("X-Device-Id", UUID.randomUUID().toString());

    assertThat(refusal(new AppVersionInterceptor(new AppVersionPolicy("")), request)).isNull();
  }

  @Test
  void aMinimumThatIsntAVersionStopsTheApplicationStarting() {
    assertThatIllegalArgumentException().isThrownBy(() -> new AppVersionPolicy("1.6"));
  }

  /** Runs the check as a request does: after RequestIdFilter has read the headers. */
  static DomainException refusal(AppVersionInterceptor check, MockHttpServletRequest request) {
    AtomicReference<DomainException> refused = new AtomicReference<>();
    try {
      new RequestIdFilter()
          .doFilter(
              request,
              new MockHttpServletResponse(),
              (req, res) -> {
                try {
                  check.preHandle(request, new MockHttpServletResponse(), new Object());
                } catch (DomainException e) {
                  refused.set(e);
                }
              });
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
    return refused.get();
  }
}
