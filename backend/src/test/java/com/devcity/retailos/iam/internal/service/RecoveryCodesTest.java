package com.devcity.retailos.iam.internal.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/** AUTN-08: ten distinct recovery codes, stored as hashes, typed in any case. */
class RecoveryCodesTest {

  final RecoveryCodes codes = new RecoveryCodes();

  @Test
  void tenDistinctCodesWithoutLookAlikes() {
    List<String> generated = codes.generate();

    assertThat(generated).hasSize(10).doesNotHaveDuplicates();
    assertThat(generated).allMatch(code -> code.matches("[a-hjkmnp-z2-9]{5}-[a-hjkmnp-z2-9]{5}"));
  }

  @Test
  void theHashIgnoresCaseHyphenAndSpaces() {
    String hash = codes.hash("abcde-fghjk");

    assertThat(codes.hash("ABCDE FGHJK")).isEqualTo(hash);
    assertThat(codes.hash(" abcdefghjk ")).isEqualTo(hash);
    assertThat(codes.hash("abcde-fghjm")).isNotEqualTo(hash);
    assertThat(hash).hasSize(64).doesNotContain("abcde");
  }
}
