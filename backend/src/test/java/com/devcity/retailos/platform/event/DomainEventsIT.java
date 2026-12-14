package com.devcity.retailos.platform.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.devcity.retailos.TestApplications;
import com.devcity.retailos.platform.id.Ids;
import com.devcity.retailos.platform.money.Money;
import com.devcity.retailos.platform.web.LogFields;
import com.devcity.retailos.platform.web.RequestContext;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.modulith.events.core.EventSerializer;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * CORE-12 (ADR-007): domain events go through the outbox in PostgreSQL 18. An event is stored with
 * the publisher's transaction and only then handed to its listener; a listener that fails gets the
 * event again when the application starts, or from the retry job while it runs (CORE-13); an
 * idempotent listener applies an event once however often it arrives. Each test starts the whole
 * application, so a restart is a real one.
 */
@Testcontainers
class DomainEventsIT {

  @Container static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

  static JdbcClient jdbc;

  /** A test event with money in it, so the stored JSON is checked too. */
  record SaleRecorded(UUID eventId, Instant occurredAt, UUID tenantId, UUID saleId, Money total)
      implements DomainEvent {

    static SaleRecorded of(String total) {
      return new SaleRecorded(
          Ids.newId(),
          Instant.parse("2026-12-10T04:12:09.120Z"),
          SHOP,
          Ids.newId(),
          Money.of(total));
    }
  }

  static final UUID SHOP = Ids.newId();

  @BeforeAll
  static void connect() {
    jdbc =
        JdbcClient.create(
            new DriverManagerDataSource(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()));
    // The test's own tables live in their own schema: Flyway owns public and refuses to migrate it
    // when it holds tables Flyway didn't create.
    jdbc.sql("create schema probe").update();
    jdbc.sql(
            "create table probe.handled_sale (event_id uuid primary key, sale_id uuid not null,"
                + " total numeric(19,4) not null)")
        .update();
    jdbc.sql("create table probe.daily_total (id int primary key, total numeric(19,4) not null)")
        .update();
  }

  @BeforeEach
  void reset() {
    // The table exists once the first test's application has run the migrations (DB-01).
    if (jdbc.sql("select to_regclass('event_publication') is not null")
        .query(Boolean.class)
        .single()) {
      jdbc.sql("delete from event_publication").update();
    }
    jdbc.sql("delete from probe.handled_sale").update();
    jdbc.sql("delete from probe.daily_total").update();
    jdbc.sql("insert into probe.daily_total values (1, 0)").update();
    TotalsListener.failing.set(false);
    TotalsListener.deliveries.set(0);
    TotalsListener.requestIds.clear();
    TotalsListener.shops.clear();
  }

  @Test
  void theListenerGetsTheEventAfterTheCommitAndItsRowIsGone() {
    SaleRecorded event = SaleRecorded.of("1250.5");

    try (ConfigurableApplicationContext app = start()) {
      app.getBean(Publisher.class).publish(event);

      await().until(() -> dailyTotal().equals(new BigDecimal("1250.5000")));
      await().until(() -> outstanding() == 0);
    }
  }

  @Test
  void aRolledBackTransactionPublishesNothing() {
    try (ConfigurableApplicationContext app = start()) {
      Publisher publisher = app.getBean(Publisher.class);

      assertThatThrownBy(() -> publisher.publishAndFail(SaleRecorded.of("10")))
          .isInstanceOf(IllegalStateException.class);

      assertThat(outstanding()).isZero();
      await().during(Duration.ofMillis(500)).until(() -> TotalsListener.deliveries.get() == 0);
    }
  }

  @Test
  void aFailedListenerGetsTheEventAgainOnTheNextStart() {
    SaleRecorded event = SaleRecorded.of("99.99");
    TotalsListener.failing.set(true);

    try (ConfigurableApplicationContext app = start()) {
      app.getBean(Publisher.class).publish(event);

      await().until(() -> TotalsListener.deliveries.get() == 1);
      await().until(() -> "FAILED".equals(status(event)));
      assertThat(dailyTotal()).isEqualByComparingTo("0");
      assertThat(storedEvent(event)).contains("\"total\":\"99.9900\"");
    }

    TotalsListener.failing.set(false);
    try (ConfigurableApplicationContext restarted = start()) {
      assertThat(restarted.isActive()).isTrue();
      await().until(() -> dailyTotal().equals(new BigDecimal("99.9900")));
      await().until(() -> outstanding() == 0);
      assertThat(TotalsListener.deliveries).hasValue(2);
    }
  }

  @Test
  void theRetryJobHandsAFailedEventBackWithoutARestart() {
    SaleRecorded event = SaleRecorded.of("12.5");
    TotalsListener.failing.set(true);

    try (ConfigurableApplicationContext app = start()) {
      app.getBean(Publisher.class).publish(event);
      await().until(() -> "FAILED".equals(status(event)));

      TotalsListener.failing.set(false);
      app.getBean(OutboxRetryJob.class).retryFailed();

      await().until(() -> dailyTotal().equals(new BigDecimal("12.5000")));
      await().until(() -> outstanding() == 0);
      assertThat(TotalsListener.deliveries).hasValue(2);
    }
  }

  @Test
  void anIdempotentListenerAppliesAnEventOnceHoweverOftenItArrives() {
    SaleRecorded event = SaleRecorded.of("40");

    try (ConfigurableApplicationContext app = start()) {
      Publisher publisher = app.getBean(Publisher.class);
      publisher.publish(event);
      await().until(() -> TotalsListener.deliveries.get() == 1 && outstanding() == 0);
      publisher.publish(event);
      await().until(() -> TotalsListener.deliveries.get() == 2 && outstanding() == 0);
    }

    assertThat(dailyTotal()).isEqualByComparingTo("40");
    assertThat(jdbc.sql("select count(*) from probe.handled_sale").query(Integer.class).single())
        .isEqualTo(1);
  }

  @Test
  void theListenerLogsWithTheRequestIdOfThePublisher() {
    try (ConfigurableApplicationContext app = start()) {
      MDC.put(LogFields.REQUEST_ID, "req-core-12");
      try {
        app.getBean(Publisher.class).publish(SaleRecorded.of("1"));
      } finally {
        MDC.clear();
      }

      await().until(() -> TotalsListener.deliveries.get() == 1);
      assertThat(TotalsListener.requestIds).containsExactly("req-core-12");
    }
  }

  @Test
  void theListenerRunsAsTheEventsShopInItsTransaction() {
    try (ConfigurableApplicationContext app = start()) {
      // Published with no shop in the thread: the listener gets it from the event (TNT-03).
      app.getBean(Publisher.class).publish(SaleRecorded.of("5"));

      await().until(() -> TotalsListener.deliveries.get() == 1);
      assertThat(TotalsListener.shops).containsExactly(SHOP + " / " + SHOP);
    }
  }

  @Test
  void storesEventsWithTheRetailOsSerializer() {
    try (ConfigurableApplicationContext app = start()) {
      assertThat(app.getBean(EventSerializer.class)).isInstanceOf(JsonEventSerializer.class);
    }
  }

  static ConfigurableApplicationContext start() {
    // The retry job doesn't wait for a failed event to age, and only runs when a test calls it.
    return TestApplications.start(
        postgres,
        Probe.class,
        "retailos.jobs.outbox-retry.min-age=0s",
        "retailos.jobs.outbox-retry.every=1h");
  }

  static BigDecimal dailyTotal() {
    return jdbc.sql("select total from probe.daily_total where id = 1")
        .query(BigDecimal.class)
        .single();
  }

  static int outstanding() {
    return jdbc.sql("select count(*) from event_publication").query(Integer.class).single();
  }

  static String status(SaleRecorded event) {
    return jdbc.sql("select status from event_publication where serialized_event like :id")
        .param("id", "%" + event.eventId() + "%")
        .query(String.class)
        .optional()
        .orElse(null);
  }

  static String storedEvent(SaleRecorded event) {
    return jdbc.sql(
            "select serialized_event from event_publication where serialized_event like :id")
        .param("id", "%" + event.eventId() + "%")
        .query(String.class)
        .single();
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class Probe {

    @Bean
    Publisher publisher(ApplicationEventPublisher events) {
      return new Publisher(events);
    }

    @Bean
    TotalsListener totalsListener(JdbcClient jdbc) {
      return new TotalsListener(jdbc);
    }
  }

  /** Publishes inside a transaction, as a module's service does. */
  static class Publisher {

    private final ApplicationEventPublisher events;

    Publisher(ApplicationEventPublisher events) {
      this.events = events;
    }

    @Transactional
    public void publish(DomainEvent event) {
      events.publishEvent(event);
    }

    @Transactional
    public void publishAndFail(DomainEvent event) {
      events.publishEvent(event);
      throw new IllegalStateException("the sale could not be recorded");
    }
  }

  /** The idempotent listener pattern from the package docs. */
  static class TotalsListener {

    static final AtomicBoolean failing = new AtomicBoolean();
    static final AtomicInteger deliveries = new AtomicInteger();
    static final List<String> requestIds = new CopyOnWriteArrayList<>();

    /**
     * The shop in the request context, and the one the listener's transaction set, per delivery.
     */
    static final List<String> shops = new CopyOnWriteArrayList<>();

    private final JdbcClient jdbc;

    TotalsListener(JdbcClient jdbc) {
      this.jdbc = jdbc;
    }

    @ApplicationModuleListener(id = "test.daily-total")
    public void on(SaleRecorded event) {
      deliveries.incrementAndGet();
      requestIds.add(String.valueOf(MDC.get(LogFields.REQUEST_ID)));
      shops.add(
          RequestContext.current().map(RequestContext::tenantId).orElse(null)
              + " / "
              + jdbc.sql("select current_setting('app.tenant_id', true)")
                  .query(String.class)
                  .single());
      int added =
          jdbc.sql(
                  "insert into probe.handled_sale (event_id, sale_id, total) values (:event, :sale,"
                      + " :total) on conflict (event_id) do nothing")
              .param("event", event.eventId())
              .param("sale", event.saleId())
              .param("total", event.total().amount())
              .update();
      if (added == 1) {
        jdbc.sql("update probe.daily_total set total = total + :total where id = 1")
            .param("total", event.total().amount())
            .update();
      }
      if (failing.get()) {
        throw new IllegalStateException("the listener failed");
      }
    }
  }
}
