package com.devcity.retailos.iam.internal.service;

import java.util.Objects;
import java.util.concurrent.Semaphore;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * Hashes and checks passwords with Argon2id (AUTN-01, ../Doc/security.html#authentication): 64 MB
 * of memory, 3 iterations, 1 lane, a 16-byte random salt and a 32-byte hash, as OWASP recommends.
 * Staff PINs use it too (AUTN-16). The secret itself is never stored or logged.
 *
 * <p>A hash records the settings it was made with ({@code $argon2id$v=19$m=65536,t=3,p=1$…}), so
 * when the settings change, {@link #check} says a stored hash was made with others and should be
 * replaced: the caller hashes the password again while it has it, at sign-in.
 *
 * <p>Each hash takes 64 MB for a moment, so only {@code
 * retailos.security.password-hashing.max-concurrent} run at once; the others wait. A burst of
 * sign-ins slows down instead of running the server out of memory (rate limits are AUTN-06).
 */
@Service
public class PasswordHasher {

  /**
   * {@code $argon2id$v=19$m=…,t=…,p=…$salt$hash}, as Spring Security and the reference tool write.
   */
  private static final Pattern ARGON2ID =
      Pattern.compile("^\\$argon2id\\$v=19\\$m=(\\d+),t=(\\d+),p=(\\d+)\\$[^$]+\\$[^$]+$");

  private final Argon2PasswordEncoder encoder;
  private final int memoryKib;
  private final int iterations;
  private final int parallelism;
  private final Semaphore slots;
  private final String dummyHash;

  public PasswordHasher(
      @Value("${retailos.security.password-hashing.memory-kib:65536}") int memoryKib,
      @Value("${retailos.security.password-hashing.iterations:3}") int iterations,
      @Value("${retailos.security.password-hashing.parallelism:1}") int parallelism,
      @Value("${retailos.security.password-hashing.max-concurrent:4}") int maxConcurrent) {
    this.memoryKib = memoryKib;
    this.iterations = iterations;
    this.parallelism = parallelism;
    this.encoder = new Argon2PasswordEncoder(16, 32, parallelism, memoryKib, iterations);
    this.slots = new Semaphore(maxConcurrent, true);
    this.dummyHash = encoder.encode("a password no one has: it only makes the time the same");
  }

  /** The secret's Argon2id hash with the current settings and a new salt. */
  public String hash(CharSequence secret) {
    Objects.requireNonNull(secret, "secret");
    slots.acquireUninterruptibly();
    try {
      return encoder.encode(secret);
    } finally {
      slots.release();
    }
  }

  /**
   * Whether the secret matches the stored hash, and whether that hash should be replaced because it
   * was made with other settings. A missing or unreadable hash never matches: a user without a
   * password can't sign in with one.
   */
  public Check check(CharSequence secret, String storedHash) {
    Objects.requireNonNull(secret, "secret");
    if (storedHash == null || storedHash.isBlank()) {
      checkWithoutUser(secret);
      return Check.NO_MATCH;
    }
    Matcher settings = ARGON2ID.matcher(storedHash);
    if (!settings.matches()) {
      checkWithoutUser(secret);
      return Check.NO_MATCH;
    }
    boolean matches;
    slots.acquireUninterruptibly();
    try {
      matches = encoder.matches(secret, storedHash);
    } finally {
      slots.release();
    }
    if (!matches) {
      return Check.NO_MATCH;
    }
    boolean sameSettings =
        Integer.parseInt(settings.group(1)) == memoryKib
            && Integer.parseInt(settings.group(2)) == iterations
            && Integer.parseInt(settings.group(3)) == parallelism;
    return sameSettings ? Check.MATCH : Check.MATCH_REHASH;
  }

  /**
   * Spends the time a check takes, for an e-mail with no user, so the answer to a wrong e-mail
   * takes as long as the answer to a wrong password and doesn't tell which e-mails exist (AUTN-07).
   * Always false.
   */
  public boolean checkWithoutUser(CharSequence secret) {
    slots.acquireUninterruptibly();
    try {
      encoder.matches(secret, dummyHash);
    } finally {
      slots.release();
    }
    return false;
  }

  /**
   * The result of {@link #check}.
   *
   * @param matches the secret is the one the hash was made from
   * @param needsRehash it matches, and the hash was made with other settings: store {@link #hash}
   *     of the secret instead
   */
  public record Check(boolean matches, boolean needsRehash) {

    static final Check NO_MATCH = new Check(false, false);
    static final Check MATCH = new Check(true, false);
    static final Check MATCH_REHASH = new Check(true, true);
  }
}
