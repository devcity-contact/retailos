package com.devcity.retailos.platform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devcity.retailos.platform.error.CommonError;
import com.devcity.retailos.platform.error.DomainException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** CORE-07: If-Match holds exactly one strong ETag, and a stale one is refused with REQ-006. */
class ExpectedVersionTest {

  @Test
  void readsTheETagItWrote() {
    assertThat(ExpectedVersion.valueOf(ETags.of(3))).isEqualTo(new ExpectedVersion(3));
    assertThat(ExpectedVersion.valueOf(" \"0\" ").version()).isZero();
    assertThat(ETags.of(42)).isEqualTo("\"42\"");
  }

  @ParameterizedTest(name = "[{0}]")
  @ValueSource(
      strings = {
        "",
        "3",
        "*",
        "W/\"3\"",
        "\"3\", \"4\"",
        "\"-1\"",
        "\"3a\"",
        "\"\"",
        "\"1234567890123456789\""
      })
  void refusesAnythingButOneStrongETag(String ifMatch) {
    assertThatThrownBy(() -> ExpectedVersion.valueOf(ifMatch))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void aStaleVersionIsChangedBySomeoneElse() {
    ExpectedVersion expected = new ExpectedVersion(3);

    expected.check(3);
    assertThat(expected.matches(4)).isFalse();
    assertThatThrownBy(() -> expected.check(4))
        .isInstanceOfSatisfying(
            DomainException.class, e -> assertThat(e.error()).isEqualTo(CommonError.CHANGED));
  }
}
