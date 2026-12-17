package com.devcity.retailos.iam.internal.web;

import com.devcity.retailos.iam.internal.service.PinSignInService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Staff PIN sign-in on a register, online (DEVC-04, screen R-02). Only a register's own token may
 * ask: the shop, branch and device come from it. Rate limited like sign-in.
 */
@RestController
class PinSignInController {

  private final PinSignInService pins;

  PinSignInController(PinSignInService pins) {
    this.pins = pins;
  }

  @PostMapping(
      path = "/api/v1/auth/pin",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("isAuthenticated() and principal.deviceOnly()")
  public ResponseEntity<PinSignedInView> pinSignIn(
      @AuthenticationPrincipal SignedInUser register,
      @Valid @RequestBody PinSignInRequest request) {
    PinSignInService.SignedIn signedIn =
        pins.signIn(
            register.tenantId(),
            register.branchId(),
            register.deviceId(),
            request.userId(),
            request.pin());
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(
            new PinSignedInView(
                signedIn.token().value(),
                signedIn.token().expiresAt(),
                signedIn.userId(),
                signedIn.fullName()));
  }

  /**
   * A person signing in on the register.
   *
   * @param userId who, picked on the register's staff screen
   * @param pin their 4 to 6 digits
   */
  record PinSignInRequest(@NotNull UUID userId, @NotBlank @Size(max = 6) String pin) {

    @Override
    public String toString() {
      return "PinSignInRequest[userId=" + userId + ", pin=***]";
    }
  }

  /**
   * The person signed in on this register.
   *
   * @param accessToken their roles, bound to this register's device and branch: send it with
   *     X-Device-Id
   * @param expiresAt when it stops working: 10 minutes from now
   */
  record PinSignedInView(String accessToken, Instant expiresAt, UUID userId, String fullName) {

    @Override
    public String toString() {
      return "PinSignedInView[***, userId=" + userId + "]";
    }
  }
}
