package com.devcity.retailos.platform.paging;

import com.devcity.retailos.platform.time.BusinessCalendar;
import java.time.Instant;
import java.time.LocalDate;

/**
 * The date filter list endpoints share (CORE-06): {@code ?from=2026-11-01&to=2026-11-30}, both days
 * included, either one optional. The dates are business dates in the branch time zone (INV-15):
 * filter a {@code business_date} column with {@link #from()} and {@link #to()} directly, and a
 * {@code timestamptz} column with {@link #start} (inclusive) and {@link #end} (exclusive). A {@code
 * to} before {@code from} is {@code VAL-001} on {@code to}.
 */
@PeriodInOrder
public record Period(LocalDate from, LocalDate to) {

  /** When {@code from} starts, as a UTC moment; {@code null} without {@code from}. */
  public Instant start(BusinessCalendar calendar) {
    return from == null ? null : calendar.startOf(from);
  }

  /** When the day after {@code to} starts: rows before it are in the period. */
  public Instant end(BusinessCalendar calendar) {
    return to == null ? null : calendar.startOf(to.plusDays(1));
  }

  /** Whether a business date is in the period. */
  public boolean contains(LocalDate date) {
    return (from == null || !date.isBefore(from)) && (to == null || !date.isAfter(to));
  }
}
