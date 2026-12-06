package com.devcity.retailos.platform.time;

import com.devcity.retailos.platform.config.RetailOsProperties;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The application's clock (CORE-03): the system clock in UTC. A test that needs a fixed time adds
 * its own {@code @Primary Clock} bean; {@link BusinessCalendar} then uses it.
 */
@Configuration(proxyBeanMethods = false)
public class TimeConfiguration {

  @Bean
  public Clock clock() {
    return Clock.systemUTC();
  }

  @Bean
  public BusinessCalendar businessCalendar(Clock clock, RetailOsProperties properties) {
    return new BusinessCalendar(clock, properties.timeZone());
  }
}
