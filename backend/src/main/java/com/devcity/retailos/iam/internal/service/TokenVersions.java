package com.devcity.retailos.iam.internal.service;

import com.devcity.retailos.iam.internal.repository.TokenVersionRepository;
import com.devcity.retailos.platform.time.BusinessCalendar;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Whether an access token's {@code ver} is still the person's (AUTN-12, ../Doc/security.html
 * #tokens). The database raises {@code app_user.token_version} when their roles or permissions
 * change or they are turned off (V9); a token with an older one is refused, and the app refreshes,
 * which gives a token with the new roles and version.
 *
 * <p>Versions are kept for {@code retailos.security.token-versions.cache-for} (15 seconds) in a
 * small in-memory map, so most requests skip the query: a change takes at most that long to reach
 * every instance, and at once on this one when it goes through {@link #raise}. Entries older than
 * that are dropped as calls come in.
 */
@Service
public class TokenVersions {

  private static final int SWEEP_AT = 10_000;

  private record Key(UUID tenantId, UUID userId) {}

  /** A version read at a time; {@code null} version for a person who can't sign in. */
  private record Known(Integer version, Instant readAt) {}

  private final TokenVersionRepository versions;
  private final BusinessCalendar calendar;
  private final Duration cacheFor;
  private final Map<Key, Known> known = new ConcurrentHashMap<>();

  public TokenVersions(
      TokenVersionRepository versions,
      BusinessCalendar calendar,
      @Value("${retailos.security.token-versions.cache-for:15s}") Duration cacheFor) {
    this.versions = versions;
    this.calendar = calendar;
    this.cacheFor = cacheFor;
  }

  /**
   * Whether a token with this version is still good for the person. Runs as the token's shop.
   *
   * @return false for an older version, or for a person turned off, archived or not of this shop
   */
  @Transactional(readOnly = true)
  public boolean isCurrent(UUID tenantId, UUID userId, int tokenVersion) {
    Instant now = calendar.now();
    Key key = new Key(tenantId, userId);
    Known found = known.get(key);
    if (found == null || !found.readAt().plus(cacheFor).isAfter(now)) {
      if (known.size() > SWEEP_AT) {
        known.values().removeIf(entry -> !entry.readAt().plus(cacheFor).isAfter(now));
      }
      found = new Known(versions.current(userId).orElse(null), now);
      known.put(key, found);
    }
    return found.version() != null && found.version() == tokenVersion;
  }

  /**
   * Ends every access token the person has now, for changes the database doesn't see itself, such
   * as a password reset (AUTN-14). Runs as the person's shop, in the caller's transaction.
   */
  @Transactional
  public void raise(UUID tenantId, UUID userId) {
    versions.raise(userId);
    known.remove(new Key(tenantId, userId));
  }

  /** How many versions are kept, for tests. */
  int size() {
    return known.size();
  }

  /** Whether a version is kept for the person, for tests. */
  boolean knows(UUID tenantId, UUID userId) {
    return Optional.ofNullable(known.get(new Key(tenantId, userId))).isPresent();
  }
}
