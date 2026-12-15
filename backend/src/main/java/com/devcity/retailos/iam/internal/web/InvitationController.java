package com.devcity.retailos.iam.internal.web;

import com.devcity.retailos.iam.internal.service.InvitationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Accepting an invitation (AUTN-15): {@code POST /api/v1/auth/invitations/accept} sets the invited
 * person's first password with the e-mailed link. Open without a token and rate limited as a
 * sign-in (AUTN-06). Then they sign in; if their role needs two-step sign-in, that first sign-in
 * asks them to set it up (AUTN-08).
 */
@RestController
class InvitationController {

  private final InvitationService invitations;

  InvitationController(InvitationService invitations) {
    this.invitations = invitations;
  }

  /** 204: the password is set; sign in with it. */
  @PostMapping(
      path = "/api/v1/auth/invitations/accept",
      consumes = MediaType.APPLICATION_JSON_VALUE)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @PreAuthorize("permitAll()")
  public ResponseEntity<Void> acceptInvitation(@Valid @RequestBody AcceptInvitation request) {
    invitations.accept(request.token(), request.password());
    return ResponseEntity.noContent().build();
  }

  /**
   * Accepting an invitation.
   *
   * @param token the token from the invitation's link
   * @param password the first password: at least 10 characters, not on the breached list
   */
  record AcceptInvitation(
      @NotBlank @Size(max = 200) String token, @NotBlank @Size(max = 1024) String password) {

    @Override
    public String toString() {
      return "AcceptInvitation[***]";
    }
  }
}
