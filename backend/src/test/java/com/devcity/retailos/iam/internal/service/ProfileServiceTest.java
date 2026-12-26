package com.devcity.retailos.iam.internal.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.iam.BranchScope;
import com.devcity.retailos.iam.internal.model.PermissionGrant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * ADMA-04: the permissions GET /api/v1/me reports, worked out as the server's own checks work them
 * out (BranchPermissionEvaluator): a role for every branch wins over one for some.
 */
class ProfileServiceTest {

  static final UUID COLOMBO = UUID.fromString("0193f6c2-0000-7000-8000-0000000000b1");
  static final UUID KANDY = UUID.fromString("0193f6c2-0000-7000-8000-0000000000b2");

  @Test
  void eachPermissionHasTheBranchesItsRolesGiveIt() {
    var scopes =
        ProfileService.scopes(
            List.of(
                new PermissionGrant("sale.create", COLOMBO),
                new PermissionGrant("sale.create", KANDY),
                new PermissionGrant("report.view", KANDY)));

    assertThat(scopes)
        .containsExactly(
            org.assertj.core.api.Assertions.entry(
                "report.view", new BranchScope(false, Set.of(KANDY))),
            org.assertj.core.api.Assertions.entry(
                "sale.create", new BranchScope(false, Set.of(COLOMBO, KANDY))));
  }

  @Test
  void aRoleForEveryBranchCountsInAllOfThem() {
    var scopes =
        ProfileService.scopes(
            List.of(
                new PermissionGrant("user.manage", KANDY),
                new PermissionGrant("user.manage", null)));

    assertThat(scopes.get("user.manage")).isEqualTo(BranchScope.ALL);
  }

  @Test
  void noRolesMeanNoPermissions() {
    assertThat(ProfileService.scopes(List.of())).isEmpty();
  }
}
