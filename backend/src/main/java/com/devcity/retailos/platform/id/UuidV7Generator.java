package com.devcity.retailos.platform.id;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.random.RandomGenerator;

/**
 * Makes UUIDv7 ids (RFC 9562, CORE-01): 48 bits of Unix time in milliseconds, then randomness, so
 * ids sort by creation time and B-tree indexes stay compact (../Doc/data-model.html#conventions).
 *
 * <p>Ids from one generator always increase, even several in the same millisecond or when the clock
 * steps back: the 12 bits after the time are a counter (RFC 9562 §6.2, method 1) that starts at a
 * random value each new millisecond, and the time never goes backwards. The other 62 bits are
 * random. The database makes the same kind of id with {@code uuidv7()}; the register makes its own
 * for the facts it creates (INV-05).
 */
public final class UuidV7Generator {

  private static final int COUNTER_BITS = 12;
  private static final int COUNTER_MAX = (1 << COUNTER_BITS) - 1;
  private static final long VERSION_7 = 0x7L << 12;
  private static final long VARIANT_RFC = 0x8000_0000_0000_0000L;
  private static final long RANDOM_62_BITS = 0x3FFF_FFFF_FFFF_FFFFL;

  private final Clock clock;
  private final RandomGenerator random;

  private long lastMillis = -1;
  private int counter;

  /** The generator for real ids: the system clock and a cryptographically strong random source. */
  public UuidV7Generator() {
    this(Clock.systemUTC(), new SecureRandom());
  }

  /** With a given clock and random source, for tests. */
  public UuidV7Generator(Clock clock, RandomGenerator random) {
    this.clock = Objects.requireNonNull(clock, "clock");
    this.random = Objects.requireNonNull(random, "random");
  }

  public synchronized UUID next() {
    long now = clock.millis();
    if (now > lastMillis) {
      lastMillis = now;
      // Start low in the counter's range, leaving room for many ids in the same millisecond.
      counter = random.nextInt(1 << (COUNTER_BITS - 1));
    } else if (counter < COUNTER_MAX) {
      counter++;
    } else {
      // 4096 ids in one millisecond, or a clock that stepped back: borrow the next millisecond.
      lastMillis++;
      counter = random.nextInt(1 << (COUNTER_BITS - 1));
    }
    long mostSignificant = (lastMillis << 16) | VERSION_7 | counter;
    long leastSignificant = VARIANT_RFC | (random.nextLong() & RANDOM_62_BITS);
    return new UUID(mostSignificant, leastSignificant);
  }

  /** True for a UUID of version 7 with the RFC 9562 variant. */
  public static boolean isV7(UUID id) {
    return id.version() == 7 && id.variant() == 2;
  }

  /** When a UUIDv7 was made, to the millisecond. */
  public static Instant timestampOf(UUID id) {
    if (!isV7(id)) {
      throw new IllegalArgumentException("Not a UUIDv7: " + id);
    }
    return Instant.ofEpochMilli(id.getMostSignificantBits() >>> 16);
  }
}
