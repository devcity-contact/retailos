package com.devcity.retailos.platform.time;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.platform.config.EnvironmentName;
import com.devcity.retailos.platform.config.RetailOsProperties;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** CORE-03: Spring gives every module a UTC clock and a calendar in the configured time zone. */
class TimeConfigurationTest {

  static final Instant NOW = Instant.parse("2026-11-19T18:30:00Z");

  final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withBean(
              RetailOsProperties.class,
              () ->
                  new RetailOsProperties(
                      EnvironmentName.TEST,
                      ZoneId.of("Asia/Colombo"),
                      new RetailOsProperties.Web(List.of(URI.create("http://localhost:5173")))))
          .withUserConfiguration(TimeConfiguration.class);

  @Test
  void theClockIsTheSystemClockInUtc() {
    runner.run(context -> {
      assertThat(context.getBean(Clock.class).getZone()).isEqualTo(ZoneOffset.UTC);
      assertThat(context.getBean(BusinessCalendar.class).zone())
          .isEqualTo(ZoneId.of("Asia/Colombo"));
    });
  }

  @Test
  void aTestCanFixTheTimeWithAPrimaryClock() {
    runner
        .withBean(
            "fixedClock",
            Clock.class,
            () -> Clock.fixed(NOW, ZoneOffset.UTC),
            definition -> definition.setPrimary(true))
        .run(context -> {
          BusinessCalendar calendar = context.getBean(BusinessCalendar.class);
          assertThat(calendar.now()).isEqualTo(NOW);
          assertThat(calendar.today()).isEqualTo(LocalDate.of(2026, 11, 20));
        });
  }
}
