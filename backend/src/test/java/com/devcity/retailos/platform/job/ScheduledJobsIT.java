package com.devcity.retailos.platform.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.devcity.retailos.TestApplications;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.scheduling.annotation.Scheduled;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * CORE-13: scheduled jobs against PostgreSQL 18. Two instances of the application run the same job,
 * and the ShedLock lock in the database lets only one of them run it at a time. The scheduler can
 * be turned off on an instance.
 */
@Testcontainers
class ScheduledJobsIT {

  @Container static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

  @BeforeEach
  void reset() {
    CountingJob.runs.set(0);
    CountingJob.running.set(0);
    CountingJob.overlapped.set(false);
    CountingJob.instances.clear();
  }

  @Test
  void twoInstancesRunALockedJobOneAtATime() throws Exception {
    try (ConfigurableApplicationContext first = start("first");
        ConfigurableApplicationContext second = start("second")) {
      assertThat(first.isActive() && second.isActive()).isTrue();
      reset();

      // Every 50 ms on each instance without the lock: about 100 runs in 2.5 s. With it, a run
      // holds the lock for at least a second, so there are at most 3 or 4.
      Thread.sleep(2_500);

      assertThat(CountingJob.runs.get()).isBetween(1, 4);
      assertThat(CountingJob.overlapped).isFalse();
    }

    JdbcClient jdbc =
        JdbcClient.create(
            new DriverManagerDataSource(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()));
    assertThat(
            jdbc.sql("select count(*) from shedlock where name = :name")
                .param("name", CountingJob.NAME)
                .query(Integer.class)
                .single())
        .isEqualTo(1);
  }

  @Test
  void anInstanceWithJobsTurnedOffRunsNone() {
    try (ConfigurableApplicationContext app = start("api-only", "retailos.jobs.enabled=false")) {
      await().during(Duration.ofMillis(700)).until(() -> CountingJob.runs.get() == 0);
      assertThat(app.getBeanProvider(LockProvider.class).getIfAvailable()).isNull();
    }
  }

  static ConfigurableApplicationContext start(String instance, String... more) {
    String[] properties = new String[more.length + 1];
    properties[0] = "test.instance=" + instance;
    System.arraycopy(more, 0, properties, 1, more.length);
    return TestApplications.start(postgres, Probe.class, properties);
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class Probe {

    @Bean
    CountingJob countingJob(org.springframework.core.env.Environment environment) {
      return new CountingJob(environment.getProperty("test.instance"));
    }
  }

  /** A job scheduled far more often than its lock allows it to run. */
  static class CountingJob {

    static final String NAME = "test.counting";
    static final AtomicInteger runs = new AtomicInteger();
    static final AtomicInteger running = new AtomicInteger();
    static final AtomicBoolean overlapped = new AtomicBoolean();
    static final Set<String> instances = ConcurrentHashMap.newKeySet();

    private final String instance;

    CountingJob(String instance) {
      this.instance = instance;
    }

    @Scheduled(fixedRate = 50)
    @SchedulerLock(name = NAME, lockAtLeastFor = "PT1S", lockAtMostFor = "PT10S")
    public void run() throws InterruptedException {
      if (running.incrementAndGet() > 1) {
        overlapped.set(true);
      }
      runs.incrementAndGet();
      instances.add(instance);
      Thread.sleep(20);
      running.decrementAndGet();
    }
  }
}
