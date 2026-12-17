package com.devcity.retailos.devices.internal.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** DEVC-05: register app versions, ordered as semantic versioning orders them. */
class AppVersionTest {

  @Test
  void versionsAreOrderedAsSemanticVersioningOrdersThem() {
    List<String> ascending =
        List.of(
            "1.5.9",
            "1.6.0-alpha",
            "1.6.0-alpha.1",
            "1.6.0-alpha.beta",
            "1.6.0-beta.2",
            "1.6.0-beta.11",
            "1.6.0-rc.1",
            "1.6.0",
            "1.6.1",
            "1.10.0",
            "2.0.0");

    for (int i = 0; i + 1 < ascending.size(); i++) {
      assertThat(AppVersion.parse(ascending.get(i)))
          .as("%s < %s", ascending.get(i), ascending.get(i + 1))
          .isLessThan(AppVersion.parse(ascending.get(i + 1)));
    }
  }

  @Test
  void aBuildPartDoesntCount() {
    assertThat(AppVersion.parse("1.6.0+b.7")).isEqualByComparingTo(AppVersion.parse("1.6.0"));
    assertThat(AppVersion.parse("1.6.0+b.7")).hasToString("1.6.0");
    assertThat(AppVersion.parse("1.7.0-rc.1")).hasToString("1.7.0-rc.1");
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "1.6", "v1.6.0", "1.6.0.1", "1.6.x", "12345.0.0"})
  void anythingElseIsNotAVersion(String text) {
    assertThatIllegalArgumentException().isThrownBy(() -> AppVersion.parse(text));
  }
}
