package com.devcity.retailos.iam.internal.service;

import com.devcity.retailos.platform.time.BusinessCalendar;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Wrong PINs per register (AUTN-16): after {@value #FAILURES} in a row the register is locked for
 * {@link #LOCKOUT}, for every person, then starts counting again; a right PIN clears the count.
 * Kept in this process, like the rate limits (AUTN-06); the register keeps its own count offline.
 */
@Component
public class PinLockouts {

  static final int FAILURES = 5;
  static final Duration LOCKOUT = Duration.ofMinutes(5);

  private record State(int failures, Instant lockedUntil) {}

  private final BusinessCalendar calendar;
  private final Map<UUID, State> devices = new ConcurrentHashMap<>();

  public PinLockouts(BusinessCalendar calendar) {
    this.calendar = calendar;
  }

  /** How long the register is still locked, or {@link Duration#ZERO} if it isn't. */
  public Duration lockedFor(UUID deviceId) {
    State state = devices.get(deviceId);
    Instant now = calendar.now();
    if (state == null || state.lockedUntil() == null || !now.isBefore(state.lockedUntil())) {
      return Duration.ZERO;
    }
    return Duration.between(now, state.lockedUntil());
  }

  /**
   * A wrong PIN on the register; the fifth in a row locks it.
   *
   * @return whether this one locked it
   */
  public boolean failed(UUID deviceId) {
    Instant now = calendar.now();
    State after =
        devices.compute(
            deviceId,
            (id, state) -> {
              int failures =
                  state == null || state.lockedUntil() != null ? 1 : state.failures() + 1;
              return failures >= FAILURES
                  ? new State(0, now.plus(LOCKOUT))
                  : new State(failures, null);
            });
    return after.lockedUntil() != null;
  }

  /** A right PIN on the register clears its count. */
  public void succeeded(UUID deviceId) {
    devices.remove(deviceId);
  }
}
