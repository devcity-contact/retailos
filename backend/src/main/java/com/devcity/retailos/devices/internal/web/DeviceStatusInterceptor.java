package com.devcity.retailos.devices.internal.web;

import com.devcity.retailos.devices.DevicesError;
import com.devcity.retailos.devices.internal.service.DeviceStatusService;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.web.RequestContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Refuses every request of a device that is locked or retired (DEVC-04, DEVC-06): {@code 403
 * DEV-002}. It runs for signed-in requests that name a device: the token check (ClientCheckFilter)
 * has already made sure the token and {@code X-Device-Id} agree. Identity can't ask Devices itself,
 * since Devices uses Identity, so the check lives here.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class DeviceStatusInterceptor implements HandlerInterceptor, WebMvcConfigurer {

  private final DeviceStatusService devices;

  DeviceStatusInterceptor(DeviceStatusService devices) {
    this.devices = devices;
  }

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    registry.addInterceptor(this).addPathPatterns("/api/**", "/sync/**");
  }

  @Override
  public boolean preHandle(
      HttpServletRequest request, HttpServletResponse response, Object handler) {
    RequestContext context = RequestContext.current().orElse(null);
    if (context != null
        && context.tenantId() != null
        && context.deviceId() != null
        && !devices.active(context.deviceId())) {
      throw new DomainException(DevicesError.DEVICE_NOT_ACTIVE);
    }
    return true;
  }
}
