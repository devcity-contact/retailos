package com.devcity.retailos.iam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devcity.retailos.IntegrationTest;
import com.devcity.retailos.iam.internal.model.RoleAssignment;
import com.devcity.retailos.iam.internal.service.PasswordHasher;
import com.devcity.retailos.iam.internal.service.PinService;
import com.devcity.retailos.iam.internal.service.RoleLimitService;
import com.devcity.retailos.iam.internal.service.RoleService;
import com.devcity.retailos.iam.internal.service.SessionService;
import com.devcity.retailos.iam.internal.service.SignInService;
import com.devcity.retailos.iam.internal.service.UserService;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.money.Money;
import com.devcity.retailos.platform.web.ExpectedVersion;
import com.devcity.retailos.testdata.TestShop;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * AUDT-03: this stage's actions in the shop's audit log, as the services do them: sign-ins and
 * their failures, sessions, PINs and register lockouts, roles, limits and people. Failures whose
 * action is refused (a wrong password, a wrong PIN) are kept although their transaction rolls back.
 */
class IamAuditIT extends IntegrationTest {

  static final String PASSWORD = "Mirissa whales at noon 7";

  @Autowired SignInService signIns;
  @Autowired SessionService sessions;
  @Autowired PinService pins;
  @Autowired RoleService roles;
  @Autowired RoleLimitService limits;
  @Autowired UserService users;
  @Autowired PasswordHasher hasher;

  TestShop shop;
  UUID owner;
  String email;

  @BeforeEach
  void aShopWithAnOwner() {
    shop = aShop("Audited shop " + UUID.randomUUID());
    owner = shop.user("Anura Owner");
    shop.grant(
        owner,
        shop.role(
            "Owner",
            Arrays.stream(Permission.values()).map(Permission::key).toArray(String[]::new)),
        null);
    email = "o." + UUID.randomUUID() + "@audit.test";
    jdbc.sql("update app_user set email = :e, password_hash = :h where id = :id")
        .param("e", email)
        .param("h", hasher.hash(PASSWORD))
        .param("id", owner)
        .update();
  }

  /** One entry, as far as these tests look. */
  record Entry(
      String action,
      UUID actor,
      UUID device,
      UUID entityId,
      String reason,
      String before,
      String after) {}

  /** The shop's entries, oldest first, read by the owner login (committed ones). */
  List<Entry> committed() {
    return jdbc.sql(
            """
            select action, actor_id as actor, device_id as device, entity_id, reason,
                   before::text as before, after::text as after
              from audit_log where tenant_id = :t order by seq
            """)
        .param("t", shop.tenant())
        .query(Entry.class)
        .list();
  }

  List<String> actions(List<Entry> entries) {
    return entries.stream().map(Entry::action).toList();
  }

  @Test
  void signInsAndFailedOnesAreLogged() {
    signIns.signIn(email, PASSWORD, null, null);
    assertThatThrownBy(() -> signIns.signIn(email, "Not the password at all", null, null))
        .isInstanceOf(DomainException.class);
    assertThatThrownBy(() -> signIns.signIn("nobody@audit.test", PASSWORD, null, null))
        .isInstanceOf(DomainException.class);

    List<Entry> entries = committed();
    assertThat(actions(entries)).containsExactly("sign_in.succeeded", "sign_in.failed");
    assertThat(entries.get(0).actor()).isEqualTo(owner);
    assertThat(entries.get(1).actor()).isEqualTo(owner);
    assertThat(entries.get(1).reason()).isEqualTo("wrong password");
  }

  @Test
  void aReusedRefreshTokenIsLogged() {
    // A cashier: an owner needs two-step sign-in, and without it gets no refresh token (AUTN-08).
    UUID cashier = shop.user("Sachini Cashier");
    shop.grant(cashier, shop.role("Till", "sale.create"), null);
    String cashierEmail = "c." + UUID.randomUUID() + "@audit.test";
    jdbc.sql("update app_user set email = :e, password_hash = :h where id = :id")
        .param("e", cashierEmail)
        .param("h", hasher.hash(PASSWORD))
        .param("id", cashier)
        .update();
    String token = signIns.signIn(cashierEmail, PASSWORD, null, null).refreshToken();
    sessions.refresh(token);

    assertThatThrownBy(() -> sessions.refresh(token)).isInstanceOf(DomainException.class);

    Entry reused = committed().getLast();
    assertThat(reused.action()).isEqualTo("session.reused");
    assertThat(reused.actor()).isEqualTo(cashier);
  }

  @Test
  void wrongPinsAndTheLockoutAreLoggedThoughTheyAreRefused() {
    jdbc.sql("update app_user set pin_hash = :h where id = :id")
        .param("h", hasher.hash("4831"))
        .param("id", owner)
        .update();
    UUID register = UUID.randomUUID();

    for (int i = 0; i < 5; i++) {
      assertThatThrownBy(() ->
              asApp(
                  shop.tenant(),
                  db -> {
                    pins.checkPin(register, owner, "9999");
                    return null;
                  }))
          .isInstanceOf(DomainException.class);
    }

    List<Entry> entries = committed();
    assertThat(actions(entries))
        .containsExactly(
            "pin.failed", "pin.failed", "pin.failed", "pin.failed", "pin.failed", "pin.locked_out");
    assertThat(entries.getFirst().actor()).isEqualTo(owner);
    assertThat(entries.getFirst().device()).isEqualTo(register);
    assertThat(entries.getLast().entityId()).isEqualTo(register);
  }

  @Test
  void roleAndLimitChangesAreLoggedWithBeforeAndAfter() {
    List<Entry> entries =
        asUser(
            shop.tenant(),
            owner,
            () -> {
              var made = roles.create(owner, "Night shift", List.of(Permission.SALE_CREATE));
              roles.change(
                  owner,
                  made.id(),
                  new ExpectedVersion(0),
                  "Night team",
                  List.of(Permission.SALE_CREATE, Permission.SALE_VOID_OPEN));
              limits.change(
                  owner,
                  made.id(),
                  new ExpectedVersion(0),
                  new RoleLimits(
                      new BigDecimal("15"),
                      Money.of("5000"),
                      RoleLimits.Above.PIN,
                      Money.of("2500"),
                      Money.ZERO));
              return inThisTransaction();
            });

    assertThat(actions(entries))
        .containsExactly("role.created", "role.changed", "role_limits.changed");
    assertThat(entries.get(0).after()).contains("\"Night shift\"").contains("sale.create");
    assertThat(entries.get(1).before()).contains("\"Night shift\"");
    assertThat(entries.get(1).after()).contains("\"Night team\"").contains("sale.void_open");
    assertThat(entries.get(2).after()).contains("\"discountMaxPct\"");
    assertThat(entries).allSatisfy(entry -> assertThat(entry.actor()).isEqualTo(owner));
  }

  @Test
  void aPersonsLifeIsLoggedWithoutTheirName() {
    UUID till = shop.role("Till", "sale.create");

    List<Entry> entries =
        asUser(
            shop.tenant(),
            owner,
            () -> {
              UUID kasun =
                  users
                      .create(owner, "Kasun Silva", null, List.of(new RoleAssignment(till, null)))
                      .account()
                      .id();
              users.change(
                  owner,
                  kasun,
                  new ExpectedVersion(0),
                  "Kasun Perera",
                  List.of(new RoleAssignment(till, null)));
              users.setPin(owner, kasun, "4831");
              users.deactivate(owner, kasun);
              return inThisTransaction();
            });

    assertThat(actions(entries))
        .containsExactly(
            "user.created", "user.roles_changed", "user.renamed", "pin.set", "user.deactivated");
    assertThat(entries)
        .allSatisfy(entry -> {
          assertThat(entry.actor()).isEqualTo(owner);
          assertThat(String.valueOf(entry.before()) + entry.after())
              .doesNotContain("Kasun")
              .doesNotContain("4831");
        });
  }

  @Test
  void theChainStillHoldsAfterAllOfIt() {
    signIns.signIn(email, PASSWORD, null, null);
    assertThatThrownBy(() -> signIns.signIn(email, "wrong", null, null))
        .isInstanceOf(DomainException.class);
    signIns.signIn(email, PASSWORD, null, null);

    List<Boolean> holds =
        jdbc.sql(
                """
                select hash = audit_entry_hash(prev_hash, tenant_id, seq, occurred_at, actor_id,
                                               approver_id, device_id, action, entity, entity_id,
                                               before, after, reason)
                       and prev_hash is not distinct from
                           lag(hash) over (partition by tenant_id order by seq)
                  from audit_log where tenant_id = :t order by seq
                """)
            .param("t", shop.tenant())
            .query(Boolean.class)
            .list();

    assertThat(holds).hasSize(3).containsOnly(true);
  }

  /** The shop's entries as the application sees them, in the current transaction. */
  List<Entry> inThisTransaction() {
    return jdbc.sql(
            """
            select action, actor_id as actor, device_id as device, entity_id, reason,
                   before::text as before, after::text as after
              from audit_log order by seq
            """)
        .query(Entry.class)
        .list();
  }
}
