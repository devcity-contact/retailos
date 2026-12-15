package com.devcity.retailos.iam;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.IntegrationTest;
import com.devcity.retailos.testdata.TestShop;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * AUTN-12 (V9): the database raises a person's token version when what their token says changes:
 * their roles, a role's permissions, a role archived, the person turned off or archived; and not
 * for anything else. The changes run as {@code retailos_app}, under row-level security.
 */
class TokenVersionTriggersIT extends IntegrationTest {

  TestShop shop;
  UUID nimal;
  UUID kumari;
  UUID manager;
  UUID cashier;

  @BeforeEach
  void aShop() {
    shop = aShop("Token version shop");
    manager = shop.role("Manager", "sale.discount.override");
    cashier = shop.role("Cashier", "sale.create");
    nimal = shop.user("Nimal Perera");
    kumari = shop.user("Kumari Silva");
    shop.grant(nimal, manager, null);
    shop.grant(kumari, cashier, null);
  }

  int versionAfter(UUID user, String sql) {
    return asApp(
        shop.tenant(),
        db -> {
          int before = version(db, user);
          db.sql(sql)
              .param("t", shop.tenant())
              .param("nimal", nimal)
              .param("kumari", kumari)
              .param("manager", manager)
              .param("cashier", cashier)
              .param("branch", shop.branch())
              .update();
          return version(db, user) - before;
        });
  }

  static int version(org.springframework.jdbc.core.simple.JdbcClient db, UUID user) {
    return db.sql("select token_version from app_user where id = :id")
        .param("id", user)
        .query(Integer.class)
        .single();
  }

  @Test
  void aRoleGivenOrTakenAwayRaisesThePersonsVersion() {
    assertThat(
            versionAfter(
                nimal,
                "insert into user_role (tenant_id, user_id, role_id, branch_id)"
                    + " values (:t, :nimal, :cashier, :branch)"))
        .isEqualTo(1);
    assertThat(
            versionAfter(
                nimal, "delete from user_role where user_id = :nimal and role_id = :manager"))
        .isEqualTo(1);
    assertThat(versionAfter(kumari, "delete from user_role where user_id = :nimal")).isZero();
  }

  @Test
  void aRolesPermissionChangeRaisesEveryoneWithIt() {
    String grant =
        "insert into role_permission (tenant_id, role_id, permission)"
            + " values (:t, :manager, 'price.edit')";

    assertThat(versionAfter(nimal, grant)).isEqualTo(1);
    assertThat(versionAfter(kumari, grant.replace("price.edit", "stock.receive"))).isZero();
    // Each step runs in its own rolled-back transaction: take away a permission the role has.
    assertThat(
            versionAfter(
                nimal,
                "delete from role_permission where role_id = :manager and permission ="
                    + " 'sale.discount.override'"))
        .isEqualTo(1);
  }

  @Test
  void archivingARoleRaisesEveryoneWithIt() {
    assertThat(versionAfter(kumari, "update role set archived_at = now() where id = :cashier"))
        .isEqualTo(1);
    assertThat(versionAfter(kumari, "update role set name = 'Till' where id = :cashier")).isZero();
  }

  @Test
  void turningSomeoneOffOrArchivingThemRaisesTheirVersion() {
    assertThat(versionAfter(nimal, "update app_user set active = false where id = :nimal"))
        .isEqualTo(1);
    assertThat(versionAfter(kumari, "update app_user set archived_at = now() where id = :kumari"))
        .isEqualTo(1);
  }

  @Test
  void otherChangesToThePersonLeaveItAlone() {
    assertThat(versionAfter(nimal, "update app_user set full_name = 'Nimal P.' where id = :nimal"))
        .isZero();
    assertThat(versionAfter(nimal, "update app_user set password_hash = 'x' where id = :nimal"))
        .isZero();
  }
}
