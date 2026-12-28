package com.devcity.retailos.iam.internal.web;

import com.devcity.retailos.iam.Permission;
import com.devcity.retailos.iam.internal.model.SignedInProfile;
import com.devcity.retailos.iam.internal.service.MyAccountService;
import com.devcity.retailos.iam.internal.service.ProfileService;
import com.devcity.retailos.iam.internal.service.TwoStepService;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The signed-in person (ADMA-01, ADMA-04): {@code GET /api/v1/me}. Any signed-in person, for
 * themselves, so no permission. A register's own token has no person and is refused; so is a token
 * that only sets up two-step sign-in ({@link ClientCheckFilter}). The admin app shows only the
 * menus and pages the roles and permissions allow; the server still checks every request. With My
 * account (ADMA-11): the language they chose, and whether two-step sign-in is on or required.
 */
@RestController
class MeController {

  private final ProfileService profiles;
  private final MyAccountService account;
  private final TwoStepService twoStep;

  MeController(ProfileService profiles, MyAccountService account, TwoStepService twoStep) {
    this.profiles = profiles;
    this.account = account;
    this.twoStep = twoStep;
  }

  @GetMapping(path = "/api/v1/me", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("isAuthenticated() and !principal.deviceOnly()")
  public ResponseEntity<MeView> me(@AuthenticationPrincipal SignedInUser user) {
    ProfileService.Me me = profiles.me(user.userId());
    SignedInProfile profile = me.profile();
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(
            new MeView(
                profile.userId(),
                profile.fullName(),
                profile.email(),
                profile.tenantId(),
                profile.branches().stream()
                    .map(branch -> new BranchView(branch.id(), branch.code(), branch.name()))
                    .toList(),
                me.roles().stream()
                    .map(role -> new MyRoleView(role.roleId(), role.roleName(), role.branchId()))
                    .toList(),
                me.permissions().entrySet().stream()
                    .flatMap(held ->
                        Permission.of(held.getKey()).stream()
                            .map(permission ->
                                new MyPermissionView(
                                    permission,
                                    held.getValue().allBranches(),
                                    held.getValue().branches().stream().sorted().toList())))
                    .toList(),
                account.language(profile.userId()).orElse(null),
                twoStep.enabled(profile.userId()),
                twoStep.required(profile.userId())));
  }

  /**
   * The signed-in person.
   *
   * @param id their user id
   * @param fullName their name
   * @param email their e-mail address
   * @param tenantId their shop
   * @param branches the branches they work in: all of the shop's, for a role given for every branch
   * @param roles the roles they hold, by name
   * @param permissions every permission they hold, by key, and where
   * @param language the language they chose (en, si, ta); absent until they choose
   * @param twoStepEnabled whether two-step sign-in is on
   * @param twoStepRequired whether a role of theirs needs it (AUTN-08), so it can't be left off
   */
  record MeView(
      UUID id,
      String fullName,
      String email,
      UUID tenantId,
      List<BranchView> branches,
      List<MyRoleView> roles,
      List<MyPermissionView> permissions,
      String language,
      boolean twoStepEnabled,
      boolean twoStepRequired) {}

  /**
   * A role they hold.
   *
   * @param id the role
   * @param name its name, e.g. Manager
   * @param branchId the branch it is held in; absent for every branch
   */
  record MyRoleView(UUID id, String name, UUID branchId) {}

  /**
   * A permission they hold, from any of their roles.
   *
   * @param permission its key, e.g. user.manage
   * @param allBranches held in every branch of the shop, new ones too
   * @param branchIds otherwise, the branches it is held in
   */
  record MyPermissionView(Permission permission, boolean allBranches, List<UUID> branchIds) {}

  /**
   * A branch they work in.
   *
   * @param id the branch id
   * @param code its code on receipts, e.g. CMB01
   * @param name its name
   */
  record BranchView(UUID id, String code, String name) {}
}
