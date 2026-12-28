package com.devcity.retailos.iam.internal.web;

import com.devcity.retailos.iam.internal.model.SignedInProfile;
import com.devcity.retailos.iam.internal.service.SignInService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Sign-in with e-mail and password (AUTN-07): {@code POST /api/v1/auth/login}. Open without a token
 * and rate limited as a sign-in (AUTN-06). The answer is never cached: it holds a token. It also
 * sets the refresh cookie (AUTN-10), except with a token that only sets up two-step sign-in.
 */
@RestController
class SignInController {

  private final SignInService signIn;

  SignInController(SignInService signIn) {
    this.signIn = signIn;
  }

  @PostMapping(
      path = "/api/v1/auth/login",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("permitAll()")
  public ResponseEntity<SignedInView> login(
      @Valid @RequestBody SignInRequest request,
      @RequestHeader(name = HttpHeaders.USER_AGENT, required = false) String userAgent) {
    SignInService.SignedIn signedIn =
        signIn.signIn(
            request.email(),
            request.password(),
            request.totpCode(),
            request.recoveryCode(),
            userAgent);
    SignedInProfile profile = signedIn.profile();
    ResponseEntity.BodyBuilder answer = ResponseEntity.ok().cacheControl(CacheControl.noStore());
    if (signedIn.refreshToken() != null) {
      // The refresh token only ever travels in its cookie (AUTN-09, AUTN-10).
      answer.header(HttpHeaders.SET_COOKIE, RefreshCookie.of(signedIn.refreshToken()));
    }
    return answer.body(
        new SignedInView(
            signedIn.token().value(),
            "Bearer",
            signedIn.token().expiresAt(),
            new UserView(profile.userId(), profile.fullName(), profile.email()),
            profile.tenantId(),
            profile.branches().stream()
                .map(branch -> new BranchView(branch.id(), branch.code(), branch.name()))
                .toList(),
            signedIn.twoStepSetupOnly()));
  }

  /**
   * What signing in sends.
   *
   * @param email the account's e-mail address, any case
   * @param password the password, as typed
   * @param totpCode the 6-digit code from the authenticator app, for an account with two-step
   *     sign-in (AUTN-08)
   * @param recoveryCode one of the account's recovery codes, instead of totpCode when the phone is
   *     lost; each works once
   */
  record SignInRequest(
      @NotBlank @Size(max = 254) String email,
      @NotBlank @Size(max = 1024) String password,
      @Pattern(regexp = "\\d{6}") String totpCode,
      @Size(max = 32) String recoveryCode) {

    @Override
    public String toString() {
      // Never the password or the code, if a request is ever logged.
      return "SignInRequest[email=***]";
    }
  }

  /**
   * A successful sign-in.
   *
   * @param accessToken the access token for {@code Authorization: Bearer}; keep it in memory only
   * @param tokenType always Bearer
   * @param expiresAt when the access token stops working, 10 minutes from now
   * @param user who signed in
   * @param tenantId their shop
   * @param branches the branches they work in
   * @param twoStepSetupRequired their role requires two-step sign-in and it isn't set up: the token
   *     works only for setting it up; sign in again afterwards
   */
  record SignedInView(
      String accessToken,
      String tokenType,
      Instant expiresAt,
      UserView user,
      UUID tenantId,
      List<BranchView> branches,
      boolean twoStepSetupRequired) {}

  /**
   * The person who signed in.
   *
   * @param id their user id
   * @param fullName their name
   * @param email their e-mail address
   */
  record UserView(UUID id, String fullName, String email) {}

  /**
   * A branch they work in.
   *
   * @param id the branch id
   * @param code its code on receipts, e.g. CMB01
   * @param name its name
   */
  record BranchView(UUID id, String code, String name) {}
}
