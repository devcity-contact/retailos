package com.devcity.retailos.iam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devcity.retailos.IntegrationTest;
import com.devcity.retailos.iam.internal.model.RoleAssignment;
import com.devcity.retailos.iam.internal.service.RoleAssignmentService;
import com.devcity.retailos.platform.error.CommonError;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.error.ErrorCode;
import com.devcity.retailos.platform.error.InvalidField;
import com.devcity.retailos.platform.error.InvalidRequestException;
import com.devcity.retailos.testdata.TestShop;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * AUTZ-03: giving people roles for one branch or every branch, as the application does it, under
 * row-level security; who may give what, and where.
 */
class RoleAssignmentIT extends IntegrationTest {

  @Autowired RoleAssignmentService assignments;

  TestShop shop;
  UUID colombo;
  UUID kandy;
  UUID ownerRole;
  UUID till;
  UUID reports;
  UUID owner;
  UUID colomboLead;
  UUID staff;

  @BeforeEach
  void aShopWithTwoBranches() {
    shop = aShop("Assignment shop " + UUID.randomUUID(), "CMB01");
    colombo = shop.branch();
    kandy = shop.branch("KDY01");
    ownerRole =
        shop.role(
            "Owner",
            Arrays.stream(Permission.values()).map(Permission::key).toArray(String[]::new));
    till = shop.role("Till", "sale.create");
    reports = shop.role("Reports", "report.view");
    owner = shop.user("Owner");
    shop.grant(owner, ownerRole, null);
    colomboLead = shop.user("Colombo lead");
    shop.grant(colomboLead, shop.role("Lead", "user.manage", "sale.create"), colombo);
    staff = shop.user("Staff");
  }

  @Test
  void anOwnerGivesRolesForOneBranchOrEvery() {
    int before = tokenVersion(staff);

    List<RoleAssignment> held =
        as(
            owner,
            () ->
                assignments.assign(
                    owner,
                    staff,
                    List.of(new RoleAssignment(till, colombo), new RoleAssignment(reports, null))));

    assertThat(held)
        .containsExactlyInAnyOrder(
            new RoleAssignment(till, colombo), new RoleAssignment(reports, null));
    assertThat(tokenVersionAfter(owner, staff, List.of(new RoleAssignment(till, colombo))))
        .isGreaterThan(before);
  }

  @Test
  void aBranchManagerGivesRolesInTheirBranchOnly() {
    assertThat(
            as(
                colomboLead,
                () ->
                    assignments.assign(
                        colomboLead, staff, List.of(new RoleAssignment(till, colombo)))))
        .containsExactly(new RoleAssignment(till, colombo));

    assertRefused(
        () ->
            as(
                colomboLead,
                () ->
                    assignments.assign(
                        colomboLead, staff, List.of(new RoleAssignment(till, kandy)))),
        IamError.PERMISSION_DENIED,
        "user.manage");
    assertRefused(
        () ->
            as(
                colomboLead,
                () ->
                    assignments.assign(
                        colomboLead, staff, List.of(new RoleAssignment(till, null)))),
        IamError.PERMISSION_DENIED,
        "user.manage");
  }

  @Test
  void nobodyGivesARoleWithMoreThanTheyHoldThere() {
    assertRefused(
        () ->
            as(
                colomboLead,
                () ->
                    assignments.assign(
                        colomboLead, staff, List.of(new RoleAssignment(reports, colombo)))),
        IamError.PERMISSION_DENIED,
        "report.view");
  }

  @Test
  void aBranchManagerLeavesOtherBranchesRolesAlone() {
    shop.grant(staff, till, kandy);

    // Taking away Kandy's role is Kandy's business.
    assertRefused(
        () -> as(colomboLead, () -> assignments.assign(colomboLead, staff, List.of())),
        IamError.PERMISSION_DENIED,
        "user.manage");
    // Keeping it and adding Colombo's is fine.
    assertThat(
            as(
                colomboLead,
                () ->
                    assignments.assign(
                        colomboLead,
                        staff,
                        List.of(
                            new RoleAssignment(till, kandy), new RoleAssignment(till, colombo)))))
        .containsExactlyInAnyOrder(
            new RoleAssignment(till, kandy), new RoleAssignment(till, colombo));
  }

  @Test
  void onlyTheShopsRolesAndBranches() {
    TestShop other = aShop("Other shop " + UUID.randomUUID(), "GAL01");
    UUID othersRole = other.role("Till", "sale.create");

    assertThatThrownBy(() ->
            as(
                owner,
                () ->
                    assignments.assign(
                        owner,
                        staff,
                        List.of(
                            new RoleAssignment(othersRole, null),
                            new RoleAssignment(till, other.branch()),
                            new RoleAssignment(till, UUID.randomUUID())))))
        .isInstanceOf(InvalidRequestException.class)
        .extracting(e -> ((InvalidRequestException) e).fields())
        .asInstanceOf(InstanceOfAssertFactories.LIST)
        .containsExactly(
            InvalidField.of("roles[0].roleId", InvalidField.INVALID),
            InvalidField.of("roles[1].branchId", InvalidField.INVALID),
            InvalidField.of("roles[2].branchId", InvalidField.INVALID));
  }

  @Test
  void anotherShopsPersonIsNotFound() {
    UUID stranger = aShop("Stranger shop " + UUID.randomUUID(), "MTR01").user("Stranger");

    assertRefused(
        () -> as(owner, () -> assignments.assign(owner, stranger, List.of())),
        CommonError.NOT_FOUND,
        null);
  }

  @Test
  void theShopKeepsSomeoneWhoManagesUsersEverywhere() {
    assertRefused(
        () -> as(owner, () -> assignments.assign(owner, owner, List.of())),
        IamError.LAST_USER_MANAGER,
        null);

    // With a second owner, the first may step down.
    UUID partner = shop.user("Partner");
    shop.grant(partner, ownerRole, null);
    assertThat(as(owner, () -> assignments.assign(owner, owner, List.of()))).isEmpty();
  }

  @Test
  void theSameRolesAgainChangeNothing() {
    shop.grant(staff, till, colombo);
    int before = tokenVersion(staff);

    assertThat(tokenVersionAfter(owner, staff, List.of(new RoleAssignment(till, colombo))))
        .isEqualTo(before);
  }

  // ---- Helpers --------------------------------------------------------------------------------

  <T> T as(UUID user, Supplier<T> work) {
    return asUser(shop.tenant(), user, work);
  }

  /** The user's token version after the change, read in the change's own (rolled back) work. */
  int tokenVersionAfter(UUID by, UUID user, List<RoleAssignment> wanted) {
    return as(
        by,
        () -> {
          assignments.assign(by, user, wanted);
          return jdbc.sql("select token_version from app_user where id = :id")
              .param("id", user)
              .query(Integer.class)
              .single();
        });
  }

  int tokenVersion(UUID user) {
    return jdbc.sql("select token_version from app_user where id = :id")
        .param("id", user)
        .query(Integer.class)
        .single();
  }

  static void assertRefused(ThrowingCallable call, ErrorCode error, Object arg) {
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
