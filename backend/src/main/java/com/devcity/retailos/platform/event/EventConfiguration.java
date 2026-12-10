package com.devcity.retailos.platform.event;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.modulith.events.core.EventSerializer;

/**
 * The outbox set-up (CORE-12). The rest is in application.yml under {@code spring.modulith.events}:
 * the table is created on start, a handled event's row is deleted, and the rows left behind are
 * handed to their listeners again when the application starts.
 */
@Configuration(proxyBeanMethods = false)
public class EventConfiguration {

  /** Stored events use the API's JSON rules, read back leniently ({@link JsonEventSerializer}). */
  @Bean
  public EventSerializer eventSerializer() {
    return new JsonEventSerializer();
  }
}
