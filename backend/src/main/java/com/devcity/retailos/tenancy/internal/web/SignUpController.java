package com.devcity.retailos.tenancy.internal.web;

import com.devcity.retailos.platform.i18n.Messages;
import com.devcity.retailos.tenancy.internal.service.SignUpService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Sign-up (BIZ-01): {@code POST /api/v1/signup} creates a new shop with its owner and first branch,
 * and {@code POST /api/v1/signup/verify} confirms the owner's e-mail address with the e-mailed
 * link. Both open without a token and rate limited as sign-ins (AUTN-06).
 */
@RestController
class SignUpController {

  private final SignUpService signUps;

  SignUpController(SignUpService signUps) {
    this.signUps = signUps;
  }

  /**
   * 201 with the new shop's id. The owner gets a link to confirm their e-mail address, in the
   * language of {@code Accept-Language}, and can sign in once they have opened it.
   */
  @PostMapping(path = "/api/v1/signup", consumes = MediaType.APPLICATION_JSON_VALUE)
  @ResponseStatus(HttpStatus.CREATED)
  @PreAuthorize("permitAll()")
  public ResponseEntity<SignedUpView> signUp(@Valid @RequestBody SignUpRequest request) {
    UUID tenantId =
        signUps.signUp(
            new SignUpService.SignUp(
                request.businessName(),
                request.ownerName(),
                request.email(),
                request.password(),
                request.branchName(),
                request.branchCode()),
            Messages.currentLanguage());
    return ResponseEntity.status(HttpStatus.CREATED).body(new SignedUpView(tenantId));
  }

  /** 204: the owner can sign in now. */
  @PostMapping(path = "/api/v1/signup/verify", consumes = MediaType.APPLICATION_JSON_VALUE)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @PreAuthorize("permitAll()")
  public ResponseEntity<Void> verifyEmail(@Valid @RequestBody VerifyRequest request) {
    signUps.confirmEmail(request.token());
    return ResponseEntity.noContent().build();
  }

  /**
   * A new shop.
   *
   * @param businessName the business's name, as on its tax documents
   * @param ownerName the owner's full name
   * @param email the owner's e-mail address, for signing in; no other account may have it
   * @param password the owner's password: at least 10 characters, not on the breached list
   * @param branchName the first branch's name
   * @param branchCode the first branch's code, part of every receipt number and never changed;
   *     {@code MAIN} when left out
   */
  record SignUpRequest(
      @NotBlank @Size(max = 200) String businessName,
      @NotBlank @Size(max = 100) String ownerName,
      @NotBlank @Email @Size(max = 254) String email,
      @NotBlank @Size(max = 1024) String password,
      @NotBlank @Size(max = 100) String branchName,
      @Pattern(regexp = BranchesController.CODE) String branchCode) {

    @Override
    public String toString() {
      return "SignUpRequest[branchCode=" + branchCode + ", ***]";
    }
  }

  /**
   * Confirming the owner's e-mail address.
   *
   * @param token the token from the link
   */
  record VerifyRequest(@NotBlank @Size(max = 200) String token) {

    @Override
    public String toString() {
      return "VerifyRequest[***]";
    }
  }

  /**
   * The new shop.
   *
   * @param tenantId its id
   */
  record SignedUpView(UUID tenantId) {}
}
