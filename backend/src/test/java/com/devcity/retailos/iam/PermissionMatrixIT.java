package com.devcity.retailos.iam;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.IntegrationTest;
import com.devcity.retailos.platform.web.RequestContext;
import com.devcity.retailos.testdata.TestShop;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * AUTZ-08: every built-in role against every permission, as the matrix on ../Doc/security.html#rbac
 * shows them ({@code shared/test-vectors/permission-matrix.json}, which {@code
 * infra/ci/permission-matrix.py} keeps equal to the page). For each role, seeded as sign-up seeds a
 * shop: its stored grants are the matrix's row, and a person holding it for one branch may use
 * exactly those permissions there and none in another branch, as {@link IamApi} answers.
 */
class PermissionMatrixIT extends IntegrationTest {

  static final Path FILE = Path.of("..", "shared", "test-vectors", "permission-matrix.json");

  /** The matrix: each role's permissions, from a non-empty cell. */
  static Map<String, Set<String>> matrix() throws IOException {
    JsonNode file = JsonMapper.builder().build().readTree(Files.readString(FILE));
    List<String> roles = new ArrayList<>();
    file.get("roles").forEach(role -> roles.add(role.asString()));
    Map<String, Set<String>> granted = new LinkedHashMap<>();
    roles.forEach(role -> granted.put(role, new TreeSet<>()));
    for (Map.Entry<String, JsonNode> row : file.get("grants").properties()) {
      for (int i = 0; i < roles.size(); i++) {
        if (!row.getValue().get(i).asString().isBlank()) {
          granted.get(roles.get(i)).add(row.getKey());
        }
      }
    }
    return granted;
  }

  static Stream<String> roles() throws IOException {
    return matrix().keySet().stream();
  }

  @Autowired IamApi access;

  TestShop shop;
  UUID colombo;
  UUID kandy;

  @BeforeEach
  void aShopAsAtSignUp() {
    shop = aShop("Matrix shop " + UUID.randomUUID(), "CMB01");
    colombo = shop.branch();
    kandy = shop.branch("KDY01");
    RequestContext.forBackgroundWork(shop.tenant())
        .run(() ->
            new TransactionTemplate(transactionManager)
                .executeWithoutResult(status ->
                    jdbc.sql("select seed_tenant_reference_data(:t)")
                        .param("t", shop.tenant())
                        .query()
                        .listOfRows()));
  }

  @Test
  void theMatrixCoversTheWholeCatalogAndEveryBuiltInRole() throws IOException {
    Set<String> catalog =
        Arrays.stream(Permission.values()).map(Permission::key).collect(Collectors.toSet());
    JsonNode file = JsonMapper.builder().build().readTree(Files.readString(FILE));
    Set<String> rows = new TreeSet<>();
    file.get("grants").properties().forEach(row -> rows.add(row.getKey()));

    assertThat(rows).containsExactlyInAnyOrderElementsOf(catalog);
    assertThat(
            jdbc.sql("select name from role where tenant_id = :t and builtin")
                .param("t", shop.tenant())
                .query(String.class)
                .list())
        .containsExactlyInAnyOrderElementsOf(matrix().keySet());
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("roles")
  void theRoleGrantsItsRowOfTheMatrix(String role) throws IOException {
    Set<String> expected = matrix().get(role);

    Set<String> stored =
        new TreeSet<>(
            jdbc.sql(
                    "select rp.permission from role_permission rp join role r"
                        + " on r.tenant_id = rp.tenant_id and r.id = rp.role_id"
                        + " where r.tenant_id = :t and r.name = :role and r.builtin")
                .param("t", shop.tenant())
                .param("role", role)
                .query(String.class)
                .list());

    assertThat(stored).as("%s's grants", role).isEqualTo(expected);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("roles")
  void someoneWithTheRoleInOneBranchHasExactlyItsPermissionsThere(String role) throws IOException {
    Set<String> expected = matrix().get(role);
    UUID person = shop.user(role + " in Colombo");
    shop.grant(person, roleId(role), colombo);

    for (Permission permission : Permission.values()) {
      boolean inColombo =
          asApp(shop.tenant(), db -> access.mayActIn(person, colombo, permission.key()));
      boolean inKandy =
          asApp(shop.tenant(), db -> access.mayActIn(person, kandy, permission.key()));

      assertThat(inColombo)
          .as("%s, %s, in their branch", role, permission.key())
          .isEqualTo(expected.contains(permission.key()));
      assertThat(inKandy).as("%s, %s, in another branch", role, permission.key()).isFalse();
    }
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("roles")
  void someoneWithTheRoleForEveryBranchHasItsPermissionsEverywhere(String role) throws IOException {
    Set<String> expected = matrix().get(role);
    UUID person = shop.user(role + " everywhere");
    shop.grant(person, roleId(role), null);

    for (Permission permission : Permission.values()) {
      BranchScope scope = asApp(shop.tenant(), db -> access.branchScope(person, permission.key()));

      assertThat(scope.allBranches())
          .as("%s, %s, every branch", role, permission.key())
          .isEqualTo(expected.contains(permission.key()));
    }
  }

  UUID roleId(String name) {
    return jdbc.sql("select id from role where tenant_id = :t and name = :name and builtin")
        .param("t", shop.tenant())
        .param("name", name)
        .query(UUID.class)
        .single();
  }
}
