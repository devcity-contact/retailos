package com.devcity.retailos.platform.logging;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskDecorator;

/** Log set-up beyond the JSON format in application.yml (CORE-09). */
@Configuration(proxyBeanMethods = false)
public class LoggingConfiguration {

  /**
   * Background tasks, event listeners included, log with the fields of the code that started them.
   */
  @Bean
  public TaskDecorator copyLogFields() {
    return new CopyLogFields();
  }
}
