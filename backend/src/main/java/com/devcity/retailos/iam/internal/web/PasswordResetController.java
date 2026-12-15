package com.devcity.retailos.iam.internal.web;

import com.devcity.retailos.iam.internal.service.PasswordResetService;
import com.devcity.retailos.platform.i18n.Messages;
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
 * Password reset (AUTN-14): {@code POST /api/v1/auth/password-reset} e-mails a one-time link, and
 * {@code POST /api/v1/auth/password-reset/confirm} sets a new password with it. Both open without a
 * token and rate limited as sign-ins (AUTN-06).
 */
@RestController
class PasswordResetController {

  private final PasswordResetService resets;

  PasswordResetController(PasswordResetService resets) {
    this.resets = resets;
  }

  /**
   * Always 202, whether or not the e-mail has an account, so nobody can find out which do. The
   * e-mail is in the language of {@code Accept-Language}.
   */
  @PostMapping(path = "/api/v1/auth/password-reset", consumes = MediaType.APPLICATION_JSON_VALUE)
  @ResponseStatus(HttpStatus.ACCEPTED)
  @PreAuthorize("permitAll()")
  public ResponseEntity<Void> requestPasswordReset(@Valid @RequestBody ResetRequest request) {
    resets.request(request.email(), Messages.currentLanguage());
    return ResponseEntity.accepted().build();
  }

  /** 204, and the person is signed out everywhere: every device signs in again. */
  @PostMapping(
      path = "/api/v1/auth/password-reset/confirm",
      consumes = MediaType.APPLICATION_JSON_VALUE)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @PreAuthorize("permitAll()")
  public ResponseEntity<Void> confirmPasswordReset(@Valid @RequestBody ConfirmReset request) {
    resets.confirm(request.token(), request.newPassword());
    return ResponseEntity.noContent().build();
  }

  /**
   * Asking for a reset link.
   *
   * @param email the account's e-mail address
   */
  record ResetRequest(@NotBlank @Size(max = 254) String email) {

    @Override
    public String toString() {
      return "ResetRequest[email=***]";
    }
  }

  /**
   * Setting a new password from the link.
   *
   * @param token the token from the link
   * @param newPassword the new password: at least 10 characters, not on the breached list
   */
  record ConfirmReset(
      @NotBlank @Size(max = 200) String token, @NotBlank @Size(max = 1024) String newPassword) {

    @Override
    public String toString() {
      return "ConfirmReset[***]";
    }
  }
}
