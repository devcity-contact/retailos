package com.devcity.retailos.platform.json;

import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Applies {@link JsonSettings} to the JSON mapper Spring uses for every request and response
 * (CORE-02). It runs after Spring Boot's own customizer, so its strict settings win.
 */
@Configuration(proxyBeanMethods = false)
public class JsonConfiguration {

  @Bean
  public JsonMapperBuilderCustomizer retailOsJsonSettings() {
    return JsonSettings::configure;
  }
}
