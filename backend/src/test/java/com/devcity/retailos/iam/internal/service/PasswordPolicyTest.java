package com.devcity.retailos.iam.internal.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.platform.error.InvalidField;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;

/**
 * AUTN-02: a new password needs at least 10 characters and at most 128, and may not be on the
 * bundled breached list, whatever its case or keyboard; nothing else is asked of it. The bundled
 * list is in the format the policy reads.
 */
class PasswordPolicyTest {

  static final PasswordPolicy POLICY = new PasswordPolicy();

  @Test
  void aLongEnoughPasswordNotOnTheListIsAllowed() {
    assertThat(POLICY.check("password", "Ceylon tea at 1948 feet")).isEmpty();
    // No rules about mixing letters, digits and symbols.
    assertThat(POLICY.check("password", "correct horse battery staple")).isEmpty();
  }

  @Test
  void aPasswordNeedsAtLeastTenCharacters() {
    assertThat(POLICY.check("password", "Kandy-1234")).as("exactly 10").isEmpty();
    assertThat(POLICY.check("password", "Kandy-123"))
        .containsExactly(InvalidField.of("password", InvalidField.TOO_SHORT, 10));
  }

  @Test
  void aPasswordHasAtMost128Characters() {
    assertThat(POLICY.check("password", "a".repeat(127) + "z")).isEmpty();
    assertThat(POLICY.check("password", "a".repeat(129)))
        .containsExactly(InvalidField.of("password", InvalidField.TOO_LONG, 128));
  }

  @Test
  void aMissingPasswordIsRequired() {
    assertThat(POLICY.check("newPassword", null))
        .containsExactly(InvalidField.of("newPassword", InvalidField.REQUIRED));
    assertThat(POLICY.check("newPassword", ""))
        .containsExactly(InvalidField.of("newPassword", InvalidField.REQUIRED));
  }

  @Test
  void aBreachedPasswordIsRefusedWhateverItsCase() {
    for (String password : List.of("password123", "Password123", "PASSWORD123", "qwertyuiop")) {
      assertThat(POLICY.check("password", password))
          .as(password)
          .containsExactly(InvalidField.of("password", InvalidField.BREACHED_PASSWORD));
    }
  }

  @Test
  void theSamePasswordFromAnotherKeyboardCountsTheSame() {
    // Full-width letters and digits, as some input methods type them, normalise to password123.
    assertThat(POLICY.check("password", "ｐａｓｓｗｏｒｄ１２３"))
        .containsExactly(InvalidField.of("password", InvalidField.BREACHED_PASSWORD));
  }

  @Test
  void aCharacterIsACharacterInAnyScript() {
    // Ten Sinhala letters, and ten Tamil ones: each counts as one, however many bytes it takes.
    assertThat(POLICY.check("password", "අආඇඈඉඊඋඌඍඎ")).isEmpty();
    assertThat(POLICY.check("password", "அஆஇஈஉஊஎஏஐஒ")).isEmpty();
    assertThat(POLICY.check("password", "අආඇඈඉඊඋඌඍ"))
        .containsExactly(InvalidField.of("password", InvalidField.TOO_SHORT, 10));
  }

  @Test
  void theBundledListIsInTheFormatThePolicyReads() {
    List<String> lines = new ArrayList<>(PasswordPolicy.load(PasswordPolicy.BREACHED_LIST));

    assertThat(POLICY.breachedCount()).isEqualTo(lines.size()).isGreaterThan(9000);
    assertThat(lines)
        .allSatisfy(line -> {
          String normalised =
              Normalizer.normalize(line, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
          assertThat(line).as("lower case, NFKC").isEqualTo(normalised);
          assertThat(line.codePointCount(0, line.length())).as(line).isGreaterThanOrEqualTo(10);
        });
  }
}
