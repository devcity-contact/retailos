package com.devcity.retailos.platform.web;

import jakarta.servlet.DispatcherType;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/** Our servlet filters, in pipeline order (../Doc/security.html#request-pipeline). */
@Configuration(proxyBeanMethods = false)
public class WebConfiguration {

  /**
   * Filter 2: first of ours, before Spring Security, so even its refusals carry the id. Right after
   * Spring's observation filter (order HIGHEST_PRECEDENCE + 1), whose server span gives the request
   * its trace and span ids (OBS-02).
   */
  @Bean
  public FilterRegistrationBean<RequestIdFilter> requestIdFilter() {
    FilterRegistrationBean<RequestIdFilter> registration =
        new FilterRegistrationBean<>(new RequestIdFilter());
    registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 2);
    registration.setDispatcherTypes(
        DispatcherType.REQUEST, DispatcherType.ASYNC, DispatcherType.ERROR);
    return registration;
  }
}
