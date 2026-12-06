package com.devcity.archfixture.sales.internal.service;

import java.time.Instant;
import java.time.LocalDate;
import java.util.function.Supplier;

/** Bad: reads the computer's clock and time zone instead of BusinessCalendar (CORE-03). */
public class ShiftService {

  LocalDate businessDate() {
    return LocalDate.now();
  }

  Supplier<Instant> clock() {
    return Instant::now;
  }
}
