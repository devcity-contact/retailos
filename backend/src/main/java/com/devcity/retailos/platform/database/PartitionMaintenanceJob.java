package com.devcity.retailos.platform.database;

import java.time.LocalDate;
import java.util.List;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Keeps the monthly partitions of the large fact tables ready ahead of time (DB-10,
 * ../Doc/data-model.html#partitioning): sale, sale_line, payment, stock_movement and audit_log.
 * Every night it makes sure this month and the next {@code retailos.jobs.partitions.months-ahead}
 * (3) exist, through the database function {@code ensure_partitions_ahead}, which runs as the
 * schema's owner because the application's role can't create tables (DB-02).
 *
 * <p>A row whose day has no partition is never refused: it lands in the table's default partition.
 * If the default partition already holds rows for a month, that month can't be created; the rows
 * stay where they are, readable as usual, and the job logs a warning for an operator.
 *
 * <p>Not per tenant: partitions are shared by every shop, so it doesn't use {@code
 * TenantJobRunner}, and it touches no shop's rows. Safe to run again.
 */
@Component
class PartitionMaintenanceJob {

  static final String NAME = "platform.partitions-ahead";

  private static final Logger log = LoggerFactory.getLogger(PartitionMaintenanceJob.class);

  /** One table's month and what happened to it: created, exists or blocked. */
  record Outcome(String table, LocalDate month, String result) {}

  private final JdbcClient jdbc;
  private final int monthsAhead;

  PartitionMaintenanceJob(
      JdbcClient jdbc, @Value("${retailos.jobs.partitions.months-ahead:3}") int monthsAhead) {
    this.jdbc = jdbc;
    this.monthsAhead = monthsAhead;
  }

  @Scheduled(cron = "${retailos.jobs.partitions.cron:0 15 2 * * *}", zone = "Asia/Colombo")
  @SchedulerLock(name = NAME, lockAtMostFor = "PT30M")
  void run() {
    ensureAhead();
  }

  List<Outcome> ensureAhead() {
    List<Outcome> outcomes =
        jdbc.sql("select parent, month, result from ensure_partitions_ahead(:months)")
            .param("months", monthsAhead)
            .query((rs, row) ->
                new Outcome(
                    rs.getString("parent"),
                    rs.getObject("month", LocalDate.class),
                    rs.getString("result")))
            .list();
    for (Outcome outcome : outcomes) {
      if ("created".equals(outcome.result())) {
        log.info("Created the {} partition of {}", outcome.month(), outcome.table());
      } else if ("blocked".equals(outcome.result())) {
        log.warn(
            "Can't create the {} partition of {}: its default partition already holds rows for"
                + " that month. They stay readable there; see data-model.html#partitioning.",
            outcome.month(),
            outcome.table());
      }
    }
    return outcomes;
  }
}
