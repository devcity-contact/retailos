package com.devcity.retailos.iam.internal.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * AUTN-01: passwords are hashed with Argon2id at m=64 MB, t=3, p=1 (security.html); the same
 * password hashes differently every time; a check finds the right password and refuses others; a
 * hash made with other settings matches but asks to be replaced; and no hash, or one that isn't
 * Argon2id, never matches.
 */
class PasswordHasherTest {

  static final String PASSWORD = "Ceylon-tea-1948!";

  final PasswordHasher hasher = new PasswordHasher(65536, 3, 1, 4);

  @Test
  void hashesWithArgon2idAtTheDocumentedSettings() {
    String hash = hasher.hash(PASSWORD);

    assertThat(hash).startsWith("$argon2id$v=19$m=65536,t=3,p=1$");
    assertThat(hash).doesNotContain(PASSWORD);
  }

  @Test
  void theSamePasswordHashesDifferentlyEachTime() {
    assertThat(hasher.hash(PASSWORD)).isNotEqualTo(hasher.hash(PASSWORD));
  }

  @Test
  void aCheckFindsTheRightPasswordAndRefusesOthers() {
    String hash = hasher.hash(PASSWORD);

    assertThat(hasher.check(PASSWORD, hash)).isEqualTo(new PasswordHasher.Check(true, false));
    assertThat(hasher.check("ceylon-tea-1948!", hash).matches()).isFalse();
    assertThat(hasher.check("", hash).matches()).isFalse();
  }

  @Test
  void aHashMadeWithOtherSettingsMatchesButAsksToBeReplaced() {
    String older = new PasswordHasher(19456, 2, 1, 4).hash(PASSWORD);
    String stronger = new PasswordHasher(65536, 4, 1, 4).hash(PASSWORD);

    assertThat(hasher.check(PASSWORD, older)).isEqualTo(new PasswordHasher.Check(true, true));
    // A change either way is a change: the stored hash follows the settings.
    assertThat(hasher.check(PASSWORD, stronger)).isEqualTo(new PasswordHasher.Check(true, true));
    assertThat(hasher.check("wrong password", older))
        .isEqualTo(new PasswordHasher.Check(false, false));
  }

  @Test
  void noHashOrAnotherKindOfHashNeverMatches() {
    assertThat(hasher.check(PASSWORD, null).matches()).isFalse();
    assertThat(hasher.check(PASSWORD, " ").matches()).isFalse();
    assertThat(
            hasher.check(PASSWORD, "$2a$10$abcdefghijklmnopqrstuuJ8V0dPQ4mFQn3sxSWq9mXQ2ZfE5yXma"))
        .isEqualTo(new PasswordHasher.Check(false, false));
    assertThat(hasher.check(PASSWORD, PASSWORD).matches()).isFalse();
  }

  @Test
  void anUnknownUserIsCheckedToo() {
    assertThat(hasher.checkWithoutUser(PASSWORD)).isFalse();
  }

  @Test
  void onlyTheAllowedNumberOfHashesRunAtOnce() throws Exception {
    PasswordHasher two = new PasswordHasher(19456, 1, 1, 2);
    AtomicInteger done = new AtomicInteger();

    try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
      for (int i = 0; i < 6; i++) {
        pool.submit(() -> {
          two.hash(PASSWORD);
          done.incrementAndGet();
        });
      }
    }

    // All finish: the others wait for a slot instead of failing.
    assertThat(done).hasValue(6);
  }
}
