package com.devcity.retailos.iam;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** TNT-05: what a branch scope includes. */
class BranchScopeTest {

  final UUID colombo = UUID.randomUUID();
  final UUID kandy = UUID.randomUUID();

  @Test
  void someBranchesIncludeOnlyThose() {
    BranchScope scope = new BranchScope(false, Set.of(colombo));

    assertThat(scope.includes(colombo)).isTrue();
    assertThat(scope.includes(kandy)).isFalse();
    assertThat(scope.isEmpty()).isFalse();
  }

  @Test
  void allBranchesIncludeEveryOne() {
    assertThat(BranchScope.ALL.includes(kandy)).isTrue();
    assertThat(new BranchScope(true, Set.of(colombo))).isEqualTo(BranchScope.ALL);
  }

  @Test
  void noneIncludesNothing() {
    assertThat(BranchScope.NONE.includes(colombo)).isFalse();
    assertThat(BranchScope.NONE.isEmpty()).isTrue();
  }
}
