package com.devcity.retailos.platform.id;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** CORE-01: UUIDv7 ids (RFC 9562), time-ordered even within one millisecond. */
class UuidV7GeneratorTest {

  private static final Instant NOW = Instant.parse("2026-12-04T10:15:30.123Z");

  /** A clock the test moves by hand. */
  private static final class StepClock extends Clock {
    private Instant now;

    StepClock(Instant now) {
      this.now = now;
    }

    void set(Instant instant) {
      now = instant;
    }

    @Override
    public Instant instant() {
      return now;
    }

    @Override
    public ZoneOffset getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(java.time.ZoneId zone) {
      return this;
    }
  }

  @Test
  void isVersion7WithTheRfcVariantAndTheCreationTime() {
    UUID id = new UuidV7Generator(Clock.fixed(NOW, ZoneOffset.UTC), new Random(1)).next();

    assertThat(id.version()).isEqualTo(7);
    assertThat(id.variant()).isEqualTo(2);
    assertThat(id.toString().charAt(14)).isEqualTo('7');
    assertThat(UuidV7Generator.isV7(id)).isTrue();
    assertThat(UuidV7Generator.timestampOf(id)).isEqualTo(NOW);
  }

  @Test
  void idsInTheSameMillisecondStillIncrease() {
    UuidV7Generator generator =
        new UuidV7Generator(Clock.fixed(NOW, ZoneOffset.UTC), new Random(2));
    List<UUID> ids = new ArrayList<>();
    for (int i = 0; i < 10_000; i++) {
      ids.add(generator.next());
    }

    assertThat(ids).isSorted().doesNotHaveDuplicates();
    // More than the 12-bit counter holds in one millisecond: later ids borrow the next
    // milliseconds.
    assertThat(UuidV7Generator.timestampOf(ids.getLast())).isAfter(NOW);
  }

  @Test
  void idsKeepIncreasingWhenTheClockStepsBack() {
    StepClock clock = new StepClock(NOW);
    UuidV7Generator generator = new UuidV7Generator(clock, new Random(3));
    UUID before = generator.next();

    clock.set(NOW.minusSeconds(5));
    UUID after = generator.next();

    assertThat(after).isGreaterThan(before);
    assertThat(UuidV7Generator.timestampOf(after)).isEqualTo(NOW);
  }

  @Test
  void laterMillisecondsSortLater() {
    StepClock clock = new StepClock(NOW);
    UuidV7Generator generator = new UuidV7Generator(clock, new Random(4));
    UUID first = generator.next();
    clock.set(NOW.plusMillis(1));
    UUID second = generator.next();

    assertThat(second).isGreaterThan(first);
    assertThat(UuidV7Generator.timestampOf(second)).isEqualTo(NOW.plusMillis(1));
  }

  @Test
  void idsFromTheSharedGeneratorAreUniqueV7() {
    HashSet<UUID> ids = new HashSet<>();
    for (int i = 0; i < 1_000; i++) {
      UUID id = Ids.newId();
      assertThat(UuidV7Generator.isV7(id)).isTrue();
      ids.add(id);
    }
    assertThat(ids).hasSize(1_000);
  }

  @Test
  void refusesToReadTheTimeOfAnotherVersion() {
    assertThatThrownBy(() -> UuidV7Generator.timestampOf(UUID.randomUUID()))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
