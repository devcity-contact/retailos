package com.devcity.retailos.platform.tracing;

import io.opentelemetry.sdk.trace.export.SpanExporter;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Tracing set-up beyond Spring Boot's (OBS-02); the settings are in application.yml. */
@Configuration(proxyBeanMethods = false)
public class TracingConfiguration {

  /**
   * Every span exporter, the OTLP one included, sends only cleaned spans ({@link PrivateSpans}).
   * Static: a bean post-processor is made before the other beans.
   */
  @Bean
  static BeanPostProcessor privateSpanExporters() {
    return new BeanPostProcessor() {
      @Override
      public Object postProcessAfterInitialization(Object bean, String beanName) {
        return bean instanceof SpanExporter exporter && !(bean instanceof PrivateSpans)
            ? new PrivateSpans(exporter)
            : bean;
      }
    };
  }
}
