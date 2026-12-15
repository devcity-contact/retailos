package com.devcity.retailos.iam.internal.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.iam.internal.service.RateLimiter.Decision;
import com.devcity.retailos.platform.time.BusinessCalendar;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * AUTN-06 (api.html#rate-limits): 10 sign-ins a minute per address, then a lockout that doubles up
 * to an hour; 300 calls a minute per user; 429's Retry-After in whole seconds.
 */
class RateLimiterTest {

  /** A clock the test moves. */
  static final class TestClock extends Clock {

    Instant now = Instant.parse("2026-12-15T04:00:00Z");

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }

    void pass(Duration time) {
      now = now.plus(time);
    }
  }

  final TestClock clock = new TestClock();
  final RateLimiter limits =
      new RateLimiter(new BusinessCalendar(clock, ZoneId.of("Asia/Colombo")));

  void signInTimes(String address, int times) {
    for (int i = 0; i < times; i++) {
      assertThat(limits.signIn(address).allowed()).as("sign-in %d", i + 1).isTrue();
    }
  }

  @Test
  void tenSignInsAMinuteThenAOneMinuteLockout() {
    signInTimes("203.0.113.7", 10);

    assertThat(limits.signIn("203.0.113.7")).isEqualTo(new Decision(false, 60));
    clock.pass(Duration.ofSeconds(45));
    assertThat(limits.signIn("203.0.113.7")).isEqualTo(new Decision(false, 15));
    clock.pass(Duration.ofSeconds(15));
    assertThat(limits.signIn("203.0.113.7").allowed()).isTrue();
  }

  @Test
  void eachLockoutWithinTheHourDoublesUpToAnHour() {
    long[] lockouts = {60, 120, 240, 480, 960, 1920, 3600, 3600};
    for (long lockout : lockouts) {
      signInTimes("203.0.113.7", 10);
      Decision refused = limits.signIn("203.0.113.7");
      assertThat(refused).isEqualTo(new Decision(false, lockout));
      clock.pass(Duration.ofSeconds(lockout));
    }
  }

  @Test
  void anHourWithoutALockoutStartsAgainAtOneMinute() {
    signInTimes("203.0.113.7", 10);
    assertThat(limits.signIn("203.0.113.7").retryAfterSeconds()).isEqualTo(60);
    clock.pass(Duration.ofMinutes(1));
    signInTimes("203.0.113.7", 10);
    assertThat(limits.signIn("203.0.113.7").retryAfterSeconds()).isEqualTo(120);

    clock.pass(Duration.ofMinutes(62));
    signInTimes("203.0.113.7", 10);
    assertThat(limits.signIn("203.0.113.7").retryAfterSeconds()).isEqualTo(60);
  }

  @Test
  void eachAddressHasItsOwnLimit() {
    signInTimes("203.0.113.7", 10);
    assertThat(limits.signIn("203.0.113.7").allowed()).isFalse();

    signInTimes("198.51.100.20", 10);
  }

  @Test
  void elevenFailedSignInsLockTheAccount() {
    for (int i = 0; i < 10; i++) {
      assertThat(limits.account("Nimal@Shop.lk").allowed()).isTrue();
      limits.accountFailed("nimal@shop.lk");
    }
    assertThat(limits.account("nimal@shop.lk").allowed()).isTrue();

    limits.accountFailed(" NIMAL@shop.lk ");

    assertThat(limits.account("nimal@shop.lk")).isEqualTo(new Decision(false, 60));
    assertThat(limits.account("kumari@shop.lk").allowed()).isTrue();
  }

  @Test
  void aSuccessfulSignInClearsTheFailures() {
    for (int i = 0; i < 10; i++) {
      limits.accountFailed("nimal@shop.lk");
    }
    limits.accountSignedIn("nimal@shop.lk");

    limits.accountFailed("nimal@shop.lk");

    assertThat(limits.account("nimal@shop.lk").allowed()).isTrue();
  }

  @Test
  void threeHundredCallsAMinutePerUser() {
    UUID nimal = UUID.randomUUID();
    for (int i = 0; i < 300; i++) {
      assertThat(limits.user(nimal).allowed()).isTrue();
    }

    Decision refused = limits.user(nimal);
    assertThat(refused.allowed()).isFalse();
    assertThat(refused.retryAfterSeconds()).isEqualTo(1);
    assertThat(limits.user(UUID.randomUUID()).allowed()).isTrue();

    clock.pass(Duration.ofSeconds(1));
    assertThat(limits.user(nimal).allowed()).isTrue();
  }

  @Test
  void idleCountersAreForgotten() {
    for (int i = 0; i < 500; i++) {
      limits.signIn("10.0.0." + i);
    }
    assertThat(limits.size()).isEqualTo(500);

    // Counters are swept every 1,000 calls: the 500 addresses idle for two hours go then.
    clock.pass(Duration.ofHours(2));
    for (int i = 0; i < 600; i++) {
      limits.user(UUID.randomUUID());
    }

    assertThat(limits.size()).isEqualTo(600);
  }
}
