package com.devcity.retailos.iam;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.IntegrationTest;
import com.devcity.retailos.testdata.TestShop;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * TNT-05: a role given for a branch counts only there, one given for every branch counts in all of
 * them; read as {@code retailos_app} under row-level security, so another shop's roles count for
 * nothing.
 */
class BranchScopeIT extends IntegrationTest {

  static final String OVERRIDE = "sale.discount.override";
  static final String SELL = "sale.create";

  @Autowired IamApi iam;

  TestShop shop;
  UUID colombo;
  UUID kandy;
  UUID manager;
  UUID cashierRole;

  @BeforeEach
  void shop() {
    shop = aShop("Branch scope shop");
    colombo = shop.branch();
    kandy = shop.branch("KDY01");
    manager = shop.role("Manager", OVERRIDE, SELL);
    cashierRole = shop.role("Cashier", SELL);
  }

  boolean mayActIn(UUID user, UUID branch, String permission) {
    return asApp(shop.tenant(), jdbc -> iam.mayActIn(user, branch, permission));
  }

  BranchScope scope(UUID user, String permission) {
    return asApp(shop.tenant(), jdbc -> iam.branchScope(user, permission));
  }

  @Test
  void aManagerOfOneBranchCannotActInAnother() {
    UUID nimal = shop.user("Nimal Perera");
    shop.grant(nimal, manager, colombo);

    assertThat(mayActIn(nimal, colombo, OVERRIDE)).isTrue();
    assertThat(mayActIn(nimal, kandy, OVERRIDE)).isFalse();
    assertThat(scope(nimal, OVERRIDE)).isEqualTo(new BranchScope(false, Set.of(colombo)));
  }

  @Test
  void aRoleForEveryBranchCountsInAllOfThem() {
    UUID owner = shop.user("Sunil Fernando");
    shop.grant(owner, manager, null);

    assertThat(mayActIn(owner, colombo, OVERRIDE)).isTrue();
    assertThat(mayActIn(owner, kandy, OVERRIDE)).isTrue();
    assertThat(scope(owner, OVERRIDE)).isEqualTo(BranchScope.ALL);
  }

  @Test
  void eachRoleCountsInItsOwnBranch() {
    UUID kumari = shop.user("Kumari Silva");
    shop.grant(kumari, cashierRole, colombo);
    shop.grant(kumari, manager, kandy);

    assertThat(mayActIn(kumari, colombo, SELL)).isTrue();
    assertThat(mayActIn(kumari, kandy, SELL)).isTrue();
    assertThat(mayActIn(kumari, colombo, OVERRIDE)).isFalse();
    assertThat(mayActIn(kumari, kandy, OVERRIDE)).isTrue();
    assertThat(scope(kumari, SELL).branches()).containsExactlyInAnyOrder(colombo, kandy);
  }

  @Test
  void aPermissionNoRoleGrantsCountsNowhere() {
    UUID kumari = shop.user("Kumari Silva");
    shop.grant(kumari, cashierRole, null);

    assertThat(mayActIn(kumari, colombo, OVERRIDE)).isFalse();
    assertThat(scope(kumari, OVERRIDE)).isEqualTo(BranchScope.NONE);
  }

  @Test
  void aTurnedOffUserOrAnArchivedRoleCountsNowhere() {
    UUID left = shop.user("Left the shop");
    shop.grant(left, manager, null);
    jdbc.sql("update app_user set active = false where id = :id").param("id", left).update();
    UUID retired = shop.role("Retired role", OVERRIDE);
    UUID nimal = shop.user("Nimal Perera");
    shop.grant(nimal, retired, null);
    jdbc.sql("update role set archived_at = now() where id = :id").param("id", retired).update();

    assertThat(mayActIn(left, colombo, OVERRIDE)).isFalse();
    assertThat(mayActIn(nimal, colombo, OVERRIDE)).isFalse();
  }

  @Test
  void anotherShopsRolesCountForNothing() {
    UUID nimal = shop.user("Nimal Perera");
    shop.grant(nimal, manager, null);
    UUID otherShop = newShop("Another shop");

    boolean may = asApp(otherShop, jdbc -> iam.mayActIn(nimal, colombo, OVERRIDE));
    BranchScope scope = asApp(otherShop, jdbc -> iam.branchScope(nimal, OVERRIDE));

    assertThat(may).isFalse();
    assertThat(scope).isEqualTo(BranchScope.NONE);
  }
}
