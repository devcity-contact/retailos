package com.devcity.retailos.platform.time;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * The current time and business dates (CORE-03, INV-15). Inject this instead of calling {@code
 * Instant.now()} or {@code LocalDate.now()}, so tests can fix the time; {@code ArchitectureRules}
 * refuses those calls everywhere else.
 *
 * <ul>
 *   <li>Times are UTC {@link Instant}s, stored in {@code timestamptz} columns. {@link #now()} is
 *       cut to microseconds, the precision PostgreSQL keeps, so a time read back equals the one
 *       written.
 *   <li>A business date is the day a record counts for in reports. It is the date in the business
 *       time zone ({@code retailos.time-zone}, Asia/Colombo), never in UTC or the server's own
 *       zone. For a sale, it is the date its <em>cash session opened</em>, so a shift that runs
 *       past midnight stays on one business day (../Doc/offline-sync.html#clock).
 * </ul>
 *
 * <p>The same cases are in {@code shared/test-vectors/business-date.json} for the register.
 */
public final class BusinessCalendar {

  private final Clock clock;
  private final ZoneId zone;

  public BusinessCalendar(Clock clock, ZoneId zone) {
    this.clock = Objects.requireNonNull(clock, "clock");
    this.zone = Objects.requireNonNull(zone, "zone");
  }

  /** The same clock in another time zone, e.g. a tenant's own {@code tenant.timezone}. */
  public BusinessCalendar inZone(ZoneId otherZone) {
    return new BusinessCalendar(clock, otherZone);
  }

  /** The business time zone. */
  public ZoneId zone() {
    return zone;
  }

  /** Now, in UTC, to the microsecond (what a {@code timestamptz} column holds). */
  public Instant now() {
    return clock.instant().truncatedTo(ChronoUnit.MICROS);
  }

  /** Today's date in the business time zone. */
  public LocalDate today() {
    return dateOf(clock.instant());
  }

  /**
   * The business date of a moment: its date in the business time zone. For a sale, pass the time
   * its cash session opened.
   */
  public LocalDate dateOf(Instant at) {
    return LocalDate.ofInstant(at, zone);
  }

  /**
   * When a business date starts, as a UTC moment. A day's rows are those from {@code startOf(date)}
   * (inclusive) to {@code startOf(date.plusDays(1))} (exclusive).
   */
  public Instant startOf(LocalDate date) {
    return date.atStartOfDay(zone).toInstant();
  }
}
