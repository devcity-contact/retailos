package com.devcity.retailos.iam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devcity.retailos.IntegrationTest;
import com.devcity.retailos.iam.internal.service.PinService;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.error.TooManyRequestsException;
import com.devcity.retailos.testdata.TestShop;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * AUTZ-06: a manager's approval, as later stages ask for it, under row-level security: online with
 * their PIN on a register, and reviewed when a register's offline approval syncs.
 */
class ApprovalIT extends IntegrationTest {

  static final String PIN = "4831";

  @Autowired IamApi access;
  @Autowired PinService pins;

  TestShop shop;
  UUID colombo;
  UUID kandy;
  UUID manager;
  UUID kandyManager;
  UUID cashier;
  UUID register;

  @BeforeEach
  void aShopWithManagers() {
    shop = aShop("Approval shop " + UUID.randomUUID(), "CMB01");
    colombo = shop.branch();
    kandy = shop.branch("KDY01");
    UUID overrides = shop.role("Supervisor", "sale.discount.override", "refund.create.above_limit");
    manager = shop.user("Malini");
    shop.grant(manager, overrides, colombo);
    kandyManager = shop.user("Kumari");
    shop.grant(kandyManager, overrides, kandy);
    cashier = shop.user("Sachini");
    shop.grant(cashier, shop.role("Till", "sale.create"), null);
    // Each test its own register, so one test's wrong PINs don't lock another's.
    register = UUID.randomUUID();
  }

  // ---- Online, with a PIN -----------------------------------------------------------------------

  @Test
  void aManagerApprovesInTheirBranchWithTheirPin() {
    boolean approved =
        withPin(
            manager,
            () -> {
              access.approve(register, manager, PIN, colombo, Permission.SALE_DISCOUNT_OVERRIDE);
              return true;
            });

    assertThat(approved).isTrue();
  }

  @Test
  void aWrongPinIsRefused() {
    assertRefused(
        () ->
            withPin(
                manager,
                () -> {
                  access.approve(
                      register, manager, "9999", colombo, Permission.SALE_DISCOUNT_OVERRIDE);
                  return true;
                }),
        IamError.WRONG_PIN,
        null);
  }

  @Test
  void anotherBranchsManagerCantApproveHere() {
    assertRefused(
        () ->
            withPin(
                kandyManager,
                () -> {
                  access.approve(
                      register, kandyManager, PIN, colombo, Permission.SALE_DISCOUNT_OVERRIDE);
                  return true;
                }),
        IamError.PERMISSION_DENIED,
        "sale.discount.override");
  }

  @Test
  void aCashierCantApprove() {
    assertRefused(
        () ->
            withPin(
                cashier,
                () -> {
                  access.approve(
                      register, cashier, PIN, colombo, Permission.REFUND_CREATE_ABOVE_LIMIT);
                  return true;
                }),
        IamError.PERMISSION_DENIED,
        "refund.create.above_limit");
  }

  @Test
  void fiveWrongPinsLockTheRegister() {
    for (int i = 0; i < 5; i++) {
      assertThatThrownBy(() ->
              withPin(
                  manager,
                  () -> {
                    access.approve(
                        register, manager, "9999", colombo, Permission.SALE_DISCOUNT_OVERRIDE);
                    return true;
                  }))
          .isInstanceOf(DomainException.class);
    }

    assertThatThrownBy(() ->
            withPin(
                manager,
                () -> {
                  access.approve(
                      register, manager, PIN, colombo, Permission.SALE_DISCOUNT_OVERRIDE);
                  return true;
                }))
        .isInstanceOf(TooManyRequestsException.class);
  }

  // ---- Offline, reviewed when it syncs ----------------------------------------------------------

  @Test
  void anApprovalFromTheBranchsManagerHolds() {
    assertThat(review(manager, colombo, Permission.SALE_DISCOUNT_OVERRIDE))
        .isEqualTo(ApprovalReview.HOLDS);
  }

  @Test
  void anApprovalFromElsewhereOrWithoutThePermissionDoesnt() {
    assertThat(review(kandyManager, colombo, Permission.SALE_DISCOUNT_OVERRIDE))
        .isEqualTo(ApprovalReview.NOT_ALLOWED_THERE);
    assertThat(review(cashier, colombo, Permission.SALE_DISCOUNT_OVERRIDE))
        .isEqualTo(ApprovalReview.NOT_ALLOWED_THERE);
  }

  @Test
  void anApproverTurnedOffOrUnknown() {
    jdbc.sql("update app_user set active = false where id = :id").param("id", manager).update();
    UUID stranger = aShop("Stranger shop " + UUID.randomUUID(), "GAL01").user("Stranger");

    assertThat(review(manager, colombo, Permission.SALE_DISCOUNT_OVERRIDE))
        .isEqualTo(ApprovalReview.APPROVER_TURNED_OFF);
    assertThat(review(stranger, colombo, Permission.SALE_DISCOUNT_OVERRIDE))
        .isEqualTo(ApprovalReview.UNKNOWN_APPROVER);
    assertThat(review(UUID.randomUUID(), colombo, Permission.SALE_DISCOUNT_OVERRIDE))
        .isEqualTo(ApprovalReview.UNKNOWN_APPROVER);
    assertThat(review(null, colombo, Permission.SALE_DISCOUNT_OVERRIDE))
        .isEqualTo(ApprovalReview.UNKNOWN_APPROVER);
  }

  // ---- Helpers --------------------------------------------------------------------------------

  /** Gives the person a PIN and does the work, in one (rolled back) transaction for the shop. */
  <T> T withPin(UUID user, java.util.function.Supplier<T> work) {
    return asApp(
        shop.tenant(),
        db -> {
          pins.setPin(user, PIN);
          return work.get();
        });
  }

  ApprovalReview review(UUID approver, UUID branch, Permission permission) {
    return asApp(shop.tenant(), db -> access.review(approver, branch, permission));
  }

  static void assertRefused(
      org.assertj.core.api.ThrowableAssert.ThrowingCallable call, IamError error, String arg) {
    assertThatThrownBy(call)
        .isInstanceOfSatisfying(
            DomainException.class,
            e -> {
              assertThat(e.error()).isEqualTo(error);
              if (arg != null) {
                assertThat(e.args()).containsExactly(arg);
              }
            });
  }
}
