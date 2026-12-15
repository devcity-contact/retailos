package com.devcity.retailos.iam.internal.web;

import com.devcity.retailos.iam.internal.service.TwoStepService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Setting up two-step sign-in (AUTN-08): {@code POST /api/v1/auth/mfa/setup} then {@code POST
 * /api/v1/auth/mfa/confirm}, for the signed-in person's own account, also with a token that only
 * sets up two-step sign-in. No permission: everyone may protect their own account. The answers are
 * never cached: they hold a secret and recovery codes.
 */
@RestController
class TwoStepController {

  /** The two requests a setup-only token may make (ClientCheckFilter). */
  static final List<String> PATHS = List.of("/api/v1/auth/mfa/setup", "/api/v1/auth/mfa/confirm");

  private final TwoStepService twoStep;

  TwoStepController(TwoStepService twoStep) {
    this.twoStep = twoStep;
  }

  @PostMapping(path = "/api/v1/auth/mfa/setup", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("isAuthenticated()")
  public ResponseEntity<SetupView> setup(@AuthenticationPrincipal SignedInUser user) {
    TwoStepService.Setup setup = twoStep.startSetup(user.userId());
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(new SetupView(setup.otpauthUri(), setup.secret()));
  }

  @PostMapping(
      path = "/api/v1/auth/mfa/confirm",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("isAuthenticated()")
  public ResponseEntity<RecoveryCodesView> confirm(
      @AuthenticationPrincipal SignedInUser user, @Valid @RequestBody ConfirmRequest request) {
    List<String> codes = twoStep.confirm(user.userId(), request.code());
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(new RecoveryCodesView(codes));
  }

  /**
   * What an authenticator app needs.
   *
   * @param otpauthUri the {@code otpauth://} address to show as a QR code
   * @param secret the same secret in base32, for typing in by hand
   */
  record SetupView(String otpauthUri, String secret) {

    @Override
    public String toString() {
      return "SetupView[***]";
    }
  }

  /**
   * The code that turns two-step sign-in on.
   *
   * @param code the 6-digit code the authenticator app shows now
   */
  record ConfirmRequest(@NotBlank @Pattern(regexp = "\\d{6}") String code) {}

  /**
   * Two-step sign-in is on.
   *
   * @param recoveryCodes ten one-time codes for when the phone is lost; shown only now
   */
  record RecoveryCodesView(List<String> recoveryCodes) {

    @Override
    public String toString() {
      return "RecoveryCodesView[***]";
    }
  }
}
