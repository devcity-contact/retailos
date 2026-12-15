package com.devcity.retailos.iam.internal.service;

import com.devcity.retailos.platform.time.BusinessCalendar;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.TimeMeter;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Service;

/**
 * Rate limits (AUTN-06, ../Doc/api.html#rate-limits), with Bucket4j in this process:
 *
 * <ul>
 *   <li><b>Sign-in</b> (login, PIN, enrol, refresh): {@value #SIGN_IN_PER_MINUTE} a minute per
 *       client address, then a lockout that doubles with each time the limit is hit again, from one
 *       minute up to {@link #LONGEST_LOCKOUT}; an hour without hitting it starts the count again.
 *       The login service also locks the account itself (AUTN-07).
 *   <li><b>Failed sign-ins to one account</b> (AUTN-07): the same, {@value #SIGN_IN_PER_MINUTE}
 *       failures a minute per e-mail address then the doubling lockout, whatever address they come
 *       from; a successful sign-in clears it.
 *   <li><b>Everything else a signed-in user calls</b>: {@value #USER_PER_MINUTE} a minute per user.
 * </ul>
 *
 * <p>Time comes from {@link BusinessCalendar}, so tests can move it. Counters idle for an hour are
 * dropped as calls come in, so the maps don't grow with every address ever seen. Each instance
 * counts on its own: with more than one instance the limits are per instance, until they move to
 * PostgreSQL or Redis (tech-stack.html).
 */
@Service
public class RateLimiter {

  static final int SIGN_IN_PER_MINUTE = 10;
  static final int USER_PER_MINUTE = 300;
  static final Duration FIRST_LOCKOUT = Duration.ofMinutes(1);
  static final Duration LONGEST_LOCKOUT = Duration.ofHours(1);
  static final Duration FORGET_AFTER = Duration.ofHours(1);
  private static final int SWEEP_EVERY = 1_000;

  /** Whether a call may go on, and if not, after how many whole seconds it may try again. */
  public record Decision(boolean allowed, long retryAfterSeconds) {

    /** Go on. */
    public static final Decision ALLOWED = new Decision(true, 0);

    static Decision refused(Duration wait) {
      return new Decision(false, Math.max(1, (wait.toMillis() + 999) / 1000));
    }
  }

  private final BusinessCalendar calendar;
  private final TimeMeter time;
  private final Map<String, SignIn> signIns = new ConcurrentHashMap<>();
  private final Map<UUID, UserCalls> users = new ConcurrentHashMap<>();
  private final Map<String, SignIn> accounts = new ConcurrentHashMap<>();
  private final AtomicLong calls = new AtomicLong();

  public RateLimiter(BusinessCalendar calendar) {
    this.calendar = calendar;
    this.time =
        new TimeMeter() {
          @Override
          public long currentTimeNanos() {
            Instant now = calendar.now();
            return now.getEpochSecond() * 1_000_000_000L + now.getNano();
          }

          @Override
          public boolean isWallClockBased() {
            return true;
          }
        };
  }

  /** A sign-in request (login, PIN, enrol, refresh) from this client address. */
  public Decision signIn(String clientAddress) {
    sweepNow();
    Instant now = calendar.now();
    SignIn state = signIns.computeIfAbsent(clientAddress, address -> new SignIn(signInBucket()));
    return state.take(now);
  }

  /** Whether the account may try to sign in now, or is locked after failed sign-ins. */
  public Decision account(String email) {
    sweepNow();
    SignIn state = accounts.get(accountKey(email));
    return state == null ? Decision.ALLOWED : state.check(calendar.now());
  }

  /** A failed sign-in to the account: wrong password, or no such account. */
  public void accountFailed(String email) {
    accounts
        .computeIfAbsent(accountKey(email), key -> new SignIn(signInBucket()))
        .take(calendar.now());
  }

  /** A successful sign-in to the account clears its failures. */
  public void accountSignedIn(String email) {
    accounts.remove(accountKey(email));
  }

  private static String accountKey(String email) {
    return email.strip().toLowerCase(Locale.ROOT);
  }

  /** A call from a signed-in user, other than signing in. */
  public Decision user(UUID userId) {
    sweepNow();
    UserCalls state =
        users.computeIfAbsent(
            userId,
            id ->
                new UserCalls(
                    bucket(
                        Bandwidth.builder()
                            .capacity(USER_PER_MINUTE)
                            .refillGreedy(USER_PER_MINUTE, Duration.ofMinutes(1))
                            .build())));
    state.lastUsed = calendar.now();
    ConsumptionProbe probe = state.bucket.tryConsumeAndReturnRemaining(1);
    return probe.isConsumed()
        ? Decision.ALLOWED
        : Decision.refused(Duration.ofNanos(probe.getNanosToWaitForRefill()));
  }

  private Bucket signInBucket() {
    return bucket(
        Bandwidth.builder()
            .capacity(SIGN_IN_PER_MINUTE)
            .refillIntervally(SIGN_IN_PER_MINUTE, Duration.ofMinutes(1))
            .build());
  }

  private Bucket bucket(Bandwidth limit) {
    return Bucket.builder().addLimit(limit).withCustomTimePrecision(time).build();
  }

  private void sweepNow() {
    if (calls.incrementAndGet() % SWEEP_EVERY != 0) {
      return;
    }
    Instant cutoff = calendar.now().minus(FORGET_AFTER);
    signIns.values().removeIf(state -> state.idleSince(cutoff));
    accounts.values().removeIf(state -> state.idleSince(cutoff));
    users.values().removeIf(state -> state.lastUsed.isBefore(cutoff));
  }

  /** How many entries are kept, for tests. */
  int size() {
    return signIns.size() + users.size() + accounts.size();
  }

  /** One client address's sign-in requests: its bucket, and its lockouts. */
  private static final class SignIn {

    private final Bucket bucket;
    private int strikes;
    private Instant lockedUntil;
    private Instant lastStrike;
    private Instant lastUsed;

    SignIn(Bucket bucket) {
      this.bucket = bucket;
    }

    synchronized Decision check(Instant now) {
      return lockedUntil != null && now.isBefore(lockedUntil)
          ? Decision.refused(Duration.between(now, lockedUntil))
          : Decision.ALLOWED;
    }

    synchronized Decision take(Instant now) {
      lastUsed = now;
      if (lockedUntil != null && now.isBefore(lockedUntil)) {
        return Decision.refused(Duration.between(now, lockedUntil));
      }
      if (bucket.tryConsume(1)) {
        return Decision.ALLOWED;
      }
      if (lastStrike != null && Duration.between(lastStrike, now).compareTo(FORGET_AFTER) > 0) {
        strikes = 0;
      }
      strikes++;
      Duration lockout = FIRST_LOCKOUT.multipliedBy(1L << Math.min(strikes - 1, 12));
      if (lockout.compareTo(LONGEST_LOCKOUT) > 0) {
        lockout = LONGEST_LOCKOUT;
      }
      lastStrike = now;
      lockedUntil = now.plus(lockout);
      return Decision.refused(lockout);
    }

    synchronized boolean idleSince(Instant cutoff) {
      return lastUsed.isBefore(cutoff) && (lockedUntil == null || lockedUntil.isBefore(cutoff));
    }
  }

  /** One user's calls. */
  private static final class UserCalls {

    private final Bucket bucket;
    private volatile Instant lastUsed;

    UserCalls(Bucket bucket) {
      this.bucket = bucket;
    }
  }
}
