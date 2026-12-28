package com.devcity.retailos.iam.internal.web;

import com.devcity.retailos.iam.internal.service.MyAccountService;
import com.devcity.retailos.platform.web.NotVersioned;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * My account (ADMA-11, screen A-90): the signed-in person's own password, sign-ins and language.
 * Any person signed in, for themselves, so no permission; a register's own token has no person and
 * is refused, and so is a token that only sets up two-step sign-in ({@link ClientCheckFilter}).
 */
@RestController
@Validated
class MyAccountController {

  private final MyAccountService account;

  MyAccountController(MyAccountService account) {
    this.account = account;
  }

  @PutMapping(path = "/api/v1/me/password", consumes = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("isAuthenticated() and !principal.deviceOnly()")
  @NotVersioned("A new password replaces the old one whole, and needs the current one")
  public ResponseEntity<Void> changePassword(
      @AuthenticationPrincipal SignedInUser user, @Valid @RequestBody PasswordChange request) {
    account.changePassword(
        user.userId(), user.sessionId(), request.currentPassword(), request.newPassword());
    return ResponseEntity.noContent().build();
  }

  @PutMapping(path = "/api/v1/me/language", consumes = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("isAuthenticated() and !principal.deviceOnly()")
  @NotVersioned("The person's own choice, which only they change")
  public ResponseEntity<Void> chooseLanguage(
      @AuthenticationPrincipal SignedInUser user, @Valid @RequestBody LanguageChoice request) {
    account.setLanguage(user.userId(), request.language());
    return ResponseEntity.noContent().build();
  }

  @GetMapping(path = "/api/v1/me/sessions", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("isAuthenticated() and !principal.deviceOnly()")
  public ResponseEntity<List<SessionView>> sessions(@AuthenticationPrincipal SignedInUser user) {
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(
            account.sessions(user.userId(), user.sessionId()).stream()
                .map(found ->
                    new SessionView(
                        found.session().id(),
                        found.session().userAgent(),
                        found.session().startedAt(),
                        found.session().lastUsedAt(),
                        found.current()))
                .toList());
  }

  @DeleteMapping(path = "/api/v1/me/sessions/{id}")
  @PreAuthorize("isAuthenticated() and !principal.deviceOnly()")
  public ResponseEntity<Void> endSession(
      @AuthenticationPrincipal SignedInUser user, @PathVariable UUID id) {
    account.endSession(user.userId(), id);
    return ResponseEntity.noContent().build();
  }

  /**
   * A new password for oneself.
   *
   * @param currentPassword the password they sign in with now
   * @param newPassword the new one, as the password policy takes it (AUTN-02)
   */
  record PasswordChange(
      @NotBlank @Size(max = 1024) String currentPassword,
      @NotNull @Size(max = 1024) String newPassword) {

    @Override
    public String toString() {
      return "PasswordChange[***]";
    }
  }

  /**
   * The language to show the apps in.
   *
   * @param language en, si or ta
   */
  record LanguageChoice(@NotNull @Pattern(regexp = "en|si|ta") String language) {}

  /**
   * One of the person's sign-ins still in use.
   *
   * @param id the sign-in, to end it
   * @param userAgent the browser that signed in, as it said; absent when it didn't say
   * @param startedAt when they signed in
   * @param lastUsedAt its last refresh
   * @param current whether it is the one asking
   */
  record SessionView(
      UUID id, String userAgent, Instant startedAt, Instant lastUsedAt, boolean current) {}
}
