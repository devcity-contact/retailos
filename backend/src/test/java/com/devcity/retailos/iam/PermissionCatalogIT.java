package com.devcity.retailos.iam;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.IntegrationTest;
import java.util.Arrays;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * AUTZ-01: the catalog in code and the database's system_permissions() (V6) list the same keys, so
 * a permission is added in both places in one change.
 */
class PermissionCatalogIT extends IntegrationTest {

  @Test
  void theCodeAndTheDatabaseListTheSamePermissions() {
    var database =
        jdbc.sql("select system_permissions()").query(String.class).list().stream()
            .collect(Collectors.toSet());

    assertThat(database)
        .containsExactlyInAnyOrderElementsOf(
            Arrays.stream(Permission.values()).map(Permission::key).toList());
  }
}
