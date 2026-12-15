package com.devcity.retailos.iam;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Properties;
import org.junit.jupiter.api.Test;

/** AUTZ-01: each permission's key is unique, valid for role_permission, and described. */
class PermissionTest {

  @Test
  void keysAreUniqueAndFitRolePermission() {
    assertThat(Arrays.stream(Permission.values()).map(Permission::key))
        .doesNotHaveDuplicates()
        .allMatch(key -> key.matches("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$"));
  }

  @Test
  void aKeyFindsItsPermission() {
    assertThat(Permission.of("sale.discount.override")).hasValue(Permission.SALE_DISCOUNT_OVERRIDE);
    assertThat(Permission.of("sale.fly")).isEmpty();
  }

  @Test
  void everyPermissionIsDescribed() throws Exception {
    Properties english = new Properties();
    try (InputStream in = getClass().getResourceAsStream("/i18n/messages.properties")) {
      english.load(new InputStreamReader(in, StandardCharsets.UTF_8));
    }

    assertThat(Permission.values())
        .allSatisfy(p -> assertThat(english.getProperty("permission." + p.key())).isNotBlank());
  }
}
