package com.devcity.retailos.devices.internal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** DEVC-02: enrollment codes people can read out and type, kept only as a hash. */
class EnrollmentCodesTest {

  @Test
  void aCodeIsTwelveCharactersInGroupsOfFour() {
    String code = EnrollmentCodes.newCode();

    assertThat(code).matches("[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}");
  }

  @Test
  void codesDontRepeat() {
    Set<String> seen = new HashSet<>();
    for (int i = 0; i < 1000; i++) {
      seen.add(EnrollmentCodes.newCode());
    }
    assertThat(seen).hasSize(1000);
  }

  @Test
  void typedBackCaseSpacesAndLookalikesDontMatter() {
    assertThat(EnrollmentCodes.normalized("k7qm-3xzp-9wtb")).isEqualTo("K7QM3XZP9WTB");
    assertThat(EnrollmentCodes.normalized(" K7QM 3XZP 9WTB ")).isEqualTo("K7QM3XZP9WTB");
    assertThat(EnrollmentCodes.normalized("I0LO-0000-0000")).isEqualTo("101000000000");
    assertThat(EnrollmentCodes.hash("k7qm-3xzp-9wtb"))
        .isEqualTo(EnrollmentCodes.hash("K7QM3XZP9WTB"));
  }

  @Test
  void anythingElseIsNoCode() {
    assertThat(EnrollmentCodes.normalized("K7QM-3XZP")).isNull();
    assertThat(EnrollmentCodes.normalized("K7QM-3XZP-9WTBU")).isNull();
    assertThat(EnrollmentCodes.normalized("K7QM-3XZP-9WT!")).isNull();
    assertThat(EnrollmentCodes.normalized(null)).isNull();
    assertThatThrownBy(() -> EnrollmentCodes.hash("nope"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void theHashIsSha256InHex() {
    assertThat(EnrollmentCodes.hash(EnrollmentCodes.newCode())).matches("[0-9a-f]{64}");
  }
}
