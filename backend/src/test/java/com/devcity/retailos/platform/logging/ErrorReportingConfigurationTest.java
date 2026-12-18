package com.devcity.retailos.platform.logging;

import static org.assertj.core.api.Assertions.assertThat;

import io.sentry.Sentry;
import io.sentry.SentryOptions;
import io.sentry.spring.boot4.SentryAutoConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * Error reporting is wired as OBS-01 says: off without a DSN, harmless with an empty one, and with
 * one every event goes through {@link ErrorReports}.
 */
class ErrorReportingConfigurationTest {

  final ApplicationContextRunner contexts =
      new ApplicationContextRunner()
          .withConfiguration(AutoConfigurations.of(SentryAutoConfiguration.class))
          .withUserConfiguration(LoggingConfiguration.class);

  @AfterEach
  void closeSentry() {
    Sentry.close();
  }

  @Test
  void withoutADsnNothingIsSetUp() {
    contexts.run(context -> {
      assertThat(context).hasNotFailed();
      assertThat(context).doesNotHaveBean(SentryOptions.class);
    });
  }

  @Test
  void anEmptyDsnStartsButSendsNothing() {
    contexts
        .withPropertyValues("sentry.dsn=")
        .run(context -> {
          assertThat(context).hasNotFailed();
          assertThat(Sentry.isEnabled()).isFalse();
        });
  }

  @Test
  void withADsnEveryEventIsCleanedFirst() {
    contexts
        .withPropertyValues("sentry.dsn=https://public@sentry.invalid/1")
        .run(context -> {
          assertThat(context).hasNotFailed();
          SentryOptions options = context.getBean(SentryOptions.class);
          assertThat(options.getBeforeSend()).isInstanceOf(ErrorReports.class);
          assertThat(options.getBeforeBreadcrumb()).isInstanceOf(ErrorReports.class);
        });
  }
}
