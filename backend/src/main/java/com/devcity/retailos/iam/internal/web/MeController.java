package com.devcity.retailos.iam.internal.web;

import com.devcity.retailos.iam.internal.model.SignedInProfile;
import com.devcity.retailos.iam.internal.service.ProfileService;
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
 * The signed-in person (ADMA-01): {@code GET /api/v1/me}. Any signed-in person, for themselves, so
 * no permission. A register's own token has no person and is refused; so is a token that only sets
 * up two-step sign-in ({@link ClientCheckFilter}). ADMA-04 adds the language, roles and
 * permissions.
 */
@RestController
class MeController {

  private final ProfileService profiles;

  MeController(ProfileService profiles) {
    this.profiles = profiles;
  }

  @GetMapping(path = "/api/v1/me", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("isAuthenticated() and !principal.deviceOnly()")
  public ResponseEntity<MeView> me(@AuthenticationPrincipal SignedInUser user) {
    SignedInProfile profile = profiles.me(user.userId());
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
                    .toList()));
  }

  /**
   * The signed-in person.
   *
   * @param id their user id
   * @param fullName their name
   * @param email their e-mail address
   * @param tenantId their shop
   * @param branches the branches they work in: all of the shop's, for a role given for every branch
   */
  record MeView(UUID id, String fullName, String email, UUID tenantId, List<BranchView> branches) {}

  /**
   * A branch they work in.
   *
   * @param id the branch id
   * @param code its code on receipts, e.g. CMB01
   * @param name its name
   */
  record BranchView(UUID id, String code, String name) {}
}
