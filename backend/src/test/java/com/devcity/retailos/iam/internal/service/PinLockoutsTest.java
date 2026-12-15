package com.devcity.retailos.iam.internal.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.platform.time.BusinessCalendar;
import java.time.Duration;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** AUTN-16: five wrong PINs in a row lock the register for five minutes; a right one clears it. */
class PinLockoutsTest {

  final RateLimiterTest.TestClock clock = new RateLimiterTest.TestClock();
  final PinLockouts lockouts =
      new PinLockouts(new BusinessCalendar(clock, ZoneId.of("Asia/Colombo")));
  final UUID register = UUID.randomUUID();

  void fail(int times) {
    for (int i = 0; i < times; i++) {
      lockouts.failed(register);
    }
  }

  @Test
  void theFifthWrongPinLocksTheRegisterForFiveMinutes() {
    fail(4);
    assertThat(lockouts.lockedFor(register)).isZero();

    fail(1);

    assertThat(lockouts.lockedFor(register)).isEqualTo(Duration.ofMinutes(5));
    clock.pass(Duration.ofMinutes(3));
    assertThat(lockouts.lockedFor(register)).isEqualTo(Duration.ofMinutes(2));
    clock.pass(Duration.ofMinutes(2));
    assertThat(lockouts.lockedFor(register)).isZero();
  }

  @Test
  void afterTheLockoutTheCountStartsAgain() {
    fail(5);
    clock.pass(Duration.ofMinutes(5));

    fail(4);

    assertThat(lockouts.lockedFor(register)).isZero();
  }

  @Test
  void aRightPinClearsTheCount() {
    fail(4);
    lockouts.succeeded(register);

    fail(4);

    assertThat(lockouts.lockedFor(register)).isZero();
  }

  @Test
  void eachRegisterCountsItsOwn() {
    fail(5);

    assertThat(lockouts.lockedFor(UUID.randomUUID())).isZero();
  }
}
