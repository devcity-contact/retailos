package com.devcity.retailos.devices.internal.web;

import com.devcity.retailos.devices.DevicesError;
import com.devcity.retailos.devices.internal.model.AppVersion;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.web.RequestContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Refuses a register whose app is older than this server supports (DEVC-05, ../Doc/deployment.html
 * "Compatibility"): {@code 426 DEV-004}. The server works with register versions N and N-1, so each
 * release sets {@code retailos.devices.minimum-app-version} to N-1; empty, nothing is refused.
 *
 * <p>A register's request is one that names its device ({@code X-Device-Id}), or the enroll call.
 * The admin web app sends {@code X-App-Version} too but no device, so it is never refused. A
 * too-old register may still get its device token, push its sales and send its heartbeat, so no
 * sale is ever stranded; everything else, pulling and PIN sign-in included, waits for the update. A
 * request without a version number in {@code X-App-Version} is let through: the version is for
 * support and compatibility, not a security check, as a client can send any number.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class AppVersionInterceptor implements HandlerInterceptor, WebMvcConfigurer {

  private static final Logger log = LoggerFactory.getLogger(AppVersionInterceptor.class);

  /** What a too-old register may still do. */
  private static final Pattern STILL_ALLOWED =
      Pattern.compile("/api/v1/devices/[^/]+/token|/sync/v1/push|/sync/v1/heartbeat");

  private static final String ENROLL = "/api/v1/devices/enroll";

  private final AppVersion minimum;

  AppVersionInterceptor(@Value("${retailos.devices.minimum-app-version:}") String minimum) {
    this.minimum = minimum == null || minimum.isBlank() ? null : AppVersion.parse(minimum.strip());
  }

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    if (minimum != null) {
      registry.addInterceptor(this).addPathPatterns("/api/**", "/sync/**");
    }
  }

  @Override
  public boolean preHandle(
      HttpServletRequest request, HttpServletResponse response, Object handler) {
    RequestContext context = RequestContext.current().orElse(null);
    if (minimum == null || context == null || context.appVersion() == null) {
      return true;
    }
    String path = request.getRequestURI().substring(request.getContextPath().length());
    boolean post = "POST".equals(request.getMethod());
    boolean register = context.deviceId() != null || (post && ENROLL.equals(path));
    if (!register || (post && STILL_ALLOWED.matcher(path).matches())) {
      return true;
    }
    AppVersion version = AppVersion.parse(context.appVersion());
    if (version.compareTo(minimum) < 0) {
      log.info("Register app {} is older than {}: refused", version, minimum);
      throw new DomainException(DevicesError.APP_TOO_OLD, version.toString(), minimum.toString());
    }
    return true;
  }
}
