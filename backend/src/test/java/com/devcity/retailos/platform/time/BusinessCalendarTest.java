package com.devcity.retailos.platform.time;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** CORE-03: times in UTC, business dates in the business time zone (INV-15). */
class BusinessCalendarTest {

  /** Tests run in {@code backend/}; the register's tests read the same file. */
  static final Path VECTORS = Path.of("..", "shared", "test-vectors", "business-date.json");

  static final ZoneId COLOMBO = ZoneId.of("Asia/Colombo");

  static BusinessCalendar at(String instant) {
    return new BusinessCalendar(Clock.fixed(Instant.parse(instant), ZoneOffset.UTC), COLOMBO);
  }

  static JsonNode vectors() throws IOException {
    return JsonMapper.builder().build().readTree(Files.readString(VECTORS));
  }

  static Stream<Arguments> cases(String section, String input) throws IOException {
    JsonNode root = vectors();
    assertThat(root.get("zone").asString()).isEqualTo(COLOMBO.getId());
    List<Arguments> cases = new ArrayList<>();
    for (JsonNode item : root.get(section)) {
      cases.add(Arguments.of(item.get(input).asString(), item.get("expected").asString()));
    }
    assertThat(cases).isNotEmpty();
    return cases.stream();
  }

  static Stream<Arguments> dateOf() throws IOException {
    return cases("dateOf", "at");
  }

  static Stream<Arguments> startOf() throws IOException {
    return cases("startOf", "date");
  }

  @ParameterizedTest(name = "{0} -> {1}")
  @MethodSource
  void dateOf(String at, String expected) {
    BusinessCalendar calendar = at("2026-01-01T00:00:00Z");

    assertThat(calendar.dateOf(OffsetDateTime.parse(at).toInstant()))
        .isEqualTo(LocalDate.parse(expected));
  }

  @ParameterizedTest(name = "{0} starts at {1}")
  @MethodSource
  void startOf(String date, String expected) {
    BusinessCalendar calendar = at("2026-01-01T00:00:00Z");

    assertThat(calendar.startOf(LocalDate.parse(date))).isEqualTo(Instant.parse(expected));
  }

  @Test
  void todayIsTheDateInTheBusinessTimeZoneNotInUtc() {
    // 00:00 on 20 November in Colombo is still 19 November in UTC.
    BusinessCalendar calendar = at("2026-11-19T18:30:00Z");

    assertThat(calendar.today()).isEqualTo(LocalDate.of(2026, 11, 20));
    assertThat(calendar.inZone(ZoneOffset.UTC).today()).isEqualTo(LocalDate.of(2026, 11, 19));
  }

  @Test
  void aShiftThatRunsPastMidnightStaysOnTheDayItsCashSessionOpened() {
    BusinessCalendar calendar = at("2026-12-31T19:00:00Z");
    Instant sessionOpened = OffsetDateTime.parse("2026-12-31T22:00:00+05:30").toInstant();
    Instant saleCompleted = OffsetDateTime.parse("2027-01-01T00:40:00+05:30").toInstant();

    assertThat(calendar.dateOf(sessionOpened)).isEqualTo(LocalDate.of(2026, 12, 31));
    // The sale's own time would put it on the next day: that's why sales use the session's.
    assertThat(calendar.dateOf(saleCompleted)).isEqualTo(LocalDate.of(2027, 1, 1));
  }

  @Test
  void nowIsUtcCutToMicrosecondsLikeTimestamptz() {
    BusinessCalendar calendar = at("2026-11-19T04:12:09.123456789Z");

    assertThat(calendar.now()).isEqualTo(Instant.parse("2026-11-19T04:12:09.123456Z"));
  }

  @Test
  void nowFollowsTheClock() {
    Instant start = Instant.parse("2026-11-19T04:12:09Z");
    Clock later = Clock.offset(Clock.fixed(start, ZoneOffset.UTC), Duration.ofMinutes(5));

    assertThat(new BusinessCalendar(later, COLOMBO).now()).isEqualTo(start.plusSeconds(300));
  }

  @Test
  void aBusinessDayIsTheTimeBetweenTwoStarts() {
    BusinessCalendar calendar = at("2026-11-19T04:12:09Z");
    LocalDate day = LocalDate.of(2026, 11, 20);

    assertThat(Duration.between(calendar.startOf(day), calendar.startOf(day.plusDays(1))))
        .isEqualTo(Duration.ofHours(24));
    assertThat(calendar.dateOf(calendar.startOf(day))).isEqualTo(day);
    assertThat(calendar.dateOf(calendar.startOf(day).minusNanos(1000))).isEqualTo(day.minusDays(1));
  }

  @Test
  void inZoneKeepsTheClock() {
    BusinessCalendar calendar = at("2026-11-19T04:12:09Z");

    assertThat(calendar.inZone(ZoneOffset.UTC).now()).isEqualTo(calendar.now());
    assertThat(calendar.inZone(ZoneOffset.UTC).zone()).isEqualTo(ZoneOffset.UTC);
    assertThat(calendar.zone()).isEqualTo(COLOMBO);
  }
}
