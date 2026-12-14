package com.devcity.retailos.iam.internal.service;

import com.devcity.retailos.platform.error.InvalidField;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Which new passwords are allowed (AUTN-02, ../Doc/security.html#authn, NIST SP 800-63B): at least
 * 10 characters, at most 128, and not one of the breached passwords bundled in {@code
 * security/breached-passwords.txt}. Nothing else: no rules about mixing letters, digits and
 * symbols, and no forced change after some time, which only push people to weaker passwords.
 *
 * <p>A password is compared as NFKC-normalised Unicode, so the same password typed on another
 * keyboard counts the same, and a character is one code point, whatever its script: a Sinhala or
 * Tamil password is measured fairly. The breached list is compared without case: {@code
 * Password123!} is as guessable as {@code password123!}.
 *
 * <p>Used wherever a password is set: invite (AUTN-15), reset (AUTN-14) and change (A-90). It
 * returns field errors for a {@code VAL-001} answer rather than throwing, so the caller can report
 * every problem at once. The password is never logged or kept.
 */
@Service
public class PasswordPolicy {

  public static final int MIN_LENGTH = 10;

  /** Long enough for any passphrase, short enough that hashing it costs nothing extra. */
  public static final int MAX_LENGTH = 128;

  static final String BREACHED_LIST = "/security/breached-passwords.txt";

  private final Set<String> breached;

  /** With the bundled breached list. */
  public PasswordPolicy() {
    this(load(BREACHED_LIST));
  }

  PasswordPolicy(Set<String> breached) {
    this.breached = Set.copyOf(breached);
  }

  /**
   * What is wrong with the password as a new one, as field errors on {@code field}; empty when it
   * may be used.
   */
  public List<InvalidField> check(String field, CharSequence password) {
    Objects.requireNonNull(field, "field");
    if (password == null || password.isEmpty()) {
      return List.of(InvalidField.of(field, InvalidField.REQUIRED));
    }
    String normalised = Normalizer.normalize(password, Normalizer.Form.NFKC);
    int length = normalised.codePointCount(0, normalised.length());
    if (length < MIN_LENGTH) {
      return List.of(InvalidField.of(field, InvalidField.TOO_SHORT, MIN_LENGTH));
    }
    if (length > MAX_LENGTH) {
      return List.of(InvalidField.of(field, InvalidField.TOO_LONG, MAX_LENGTH));
    }
    if (breached.contains(normalised.toLowerCase(Locale.ROOT))) {
      return List.of(InvalidField.of(field, InvalidField.BREACHED_PASSWORD));
    }
    return List.of();
  }

  /** How many breached passwords are on the list. */
  int breachedCount() {
    return breached.size();
  }

  static Set<String> load(String resource) {
    InputStream in = PasswordPolicy.class.getResourceAsStream(resource);
    if (in == null) {
      throw new IllegalStateException("The breached-password list is missing: " + resource);
    }
    Set<String> passwords = new HashSet<>();
    try (BufferedReader reader =
        new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
      String line;
      while ((line = reader.readLine()) != null) {
        if (!line.isEmpty()) {
          passwords.add(line);
        }
      }
    } catch (IOException e) {
      throw new UncheckedIOException("Can't read the breached-password list " + resource, e);
    }
    return passwords;
  }
}
