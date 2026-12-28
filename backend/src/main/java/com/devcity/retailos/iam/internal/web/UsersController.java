package com.devcity.retailos.iam.internal.web;

import com.devcity.retailos.iam.internal.model.HeldRole;
import com.devcity.retailos.iam.internal.model.RoleAssignment;
import com.devcity.retailos.iam.internal.model.UserAccount;
import com.devcity.retailos.iam.internal.model.UserFilter;
import com.devcity.retailos.iam.internal.service.MyAccountService;
import com.devcity.retailos.iam.internal.service.UserService;
import com.devcity.retailos.iam.internal.service.UserService.Person;
import com.devcity.retailos.platform.paging.Page;
import com.devcity.retailos.platform.paging.PageParams;
import com.devcity.retailos.platform.web.ETags;
import com.devcity.retailos.platform.web.ExpectedVersion;
import com.devcity.retailos.platform.web.NotVersioned;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The shop's people, for screen A-82 (AUTZ-07, ../Doc/security.html#rbac). Every endpoint needs
 * {@code user.manage} somewhere; {@link UserService} then limits a branch manager to the people of
 * their branches, and the roles they may give.
 */
@RestController
@Validated
class UsersController {

  private final UserService users;
  private final MyAccountService accounts;

  UsersController(UserService users, MyAccountService accounts) {
    this.users = users;
    this.accounts = accounts;
  }

  @GetMapping(path = "/api/v1/users", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("hasPermission('any', 'user.manage')")
  public Page<UserAccountView> listUsers(
      @AuthenticationPrincipal SignedInUser user,
      @Valid @ParameterObject PageParams page,
      @RequestParam(required = false) UUID branchId,
      @RequestParam(required = false) UserAccount.Status status,
      @RequestParam(required = false) @Size(max = 100) String q) {
    return users
        .list(user.userId(), new UserFilter(branchId, status, q), page)
        .map(UserAccountView::of);
  }

  @PostMapping(
      path = "/api/v1/users",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("hasPermission('any', 'user.manage')")
  @ResponseStatus(HttpStatus.CREATED)
  public ResponseEntity<UserAccountView> createUser(
      @AuthenticationPrincipal SignedInUser user, @Valid @RequestBody NewUserRequest request) {
    Person person =
        users.create(user.userId(), request.fullName(), request.email(), request.assignments());
    if (request.language() != null) {
      // Their first choice of language (ADMA-11), which they can change on My account.
      accounts.setLanguage(person.account().id(), request.language());
    }
    if (person.account().email() != null) {
      users.invite(person.account().id(), request.locale());
    }
    return ResponseEntity.created(URI.create("/api/v1/users/" + person.account().id()))
        .eTag(ETags.of(person.account().version()))
        .body(UserAccountView.of(person));
  }

  @GetMapping(path = "/api/v1/users/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("hasPermission('any', 'user.manage')")
  public ResponseEntity<UserAccountView> getUser(
      @AuthenticationPrincipal SignedInUser user, @PathVariable UUID id) {
    Person person = users.get(user.userId(), id);
    return ETags.ok(UserAccountView.of(person), person.account().version());
  }

  @PutMapping(
      path = "/api/v1/users/{id}",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("hasPermission('any', 'user.manage')")
  public ResponseEntity<UserAccountView> changeUser(
      @AuthenticationPrincipal SignedInUser user,
      @PathVariable UUID id,
      @RequestHeader(HttpHeaders.IF_MATCH) ExpectedVersion expected,
      @Valid @RequestBody ChangeUserRequest request) {
    Person person =
        users.change(user.userId(), id, expected, request.fullName(), request.assignments());
    return ETags.ok(UserAccountView.of(person), person.account().version());
  }

  @PostMapping(path = "/api/v1/users/{id}/deactivate")
  @PreAuthorize("hasPermission('any', 'user.manage')")
  public ResponseEntity<Void> deactivateUser(
      @AuthenticationPrincipal SignedInUser user, @PathVariable UUID id) {
    users.deactivate(user.userId(), id);
    return ResponseEntity.noContent().build();
  }

  @PutMapping(path = "/api/v1/users/{id}/pin", consumes = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("hasPermission('any', 'user.manage')")
  @NotVersioned("A new PIN replaces the old one whole: there is no one else's change to overwrite")
  public ResponseEntity<Void> setUserPin(
      @AuthenticationPrincipal SignedInUser user,
      @PathVariable UUID id,
      @Valid @RequestBody PinRequest request) {
    users.setPin(user.userId(), id, request.pin());
    return ResponseEntity.noContent().build();
  }

  /**
   * A role to give someone.
   *
   * @param branchId the one branch it applies in; none for every branch
   */
  record RoleGrantRequest(@NotNull UUID roleId, UUID branchId) {}

  /**
   * A person to add. With an e-mail address they are invited to set a password; without one they
   * use registers with a PIN only.
   *
   * @param language the invitation e-mail's language: en, si or ta; English if not given
   * @param roles at least one, each for a branch or for every branch
   */
  record NewUserRequest(
      @NotBlank @Size(max = 100) String fullName,
      @Email @Size(max = 254) String email,
      @Pattern(regexp = "en|si|ta") String language,
      @NotNull @Size(min = 1, max = 50) List<@NotNull @Valid RoleGrantRequest> roles) {

    List<RoleAssignment> assignments() {
      return roles.stream()
          .map(role -> new RoleAssignment(role.roleId(), role.branchId()))
          .toList();
    }

    Locale locale() {
      return Locale.of(language == null ? "en" : language);
    }
  }

  /**
   * What a person becomes: their name, and exactly these roles.
   *
   * @param roles the roles they hold after the change; the ones left out are taken away
   */
  record ChangeUserRequest(
      @NotBlank @Size(max = 100) String fullName,
      @NotNull @Size(max = 50) List<@NotNull @Valid RoleGrantRequest> roles) {

    List<RoleAssignment> assignments() {
      return roles.stream()
          .map(role -> new RoleAssignment(role.roleId(), role.branchId()))
          .toList();
    }
  }

  /**
   * A new staff PIN.
   *
   * @param pin 4 to 6 digits, not too easy to guess
   */
  record PinRequest(@NotNull String pin) {

    @Override
    public String toString() {
      return "PinRequest[***]";
    }
  }

  /**
   * A role someone holds.
   *
   * @param branchId the one branch it applies in; absent for every branch
   */
  record HeldRoleView(UUID roleId, String roleName, UUID branchId) {}

  /**
   * One person.
   *
   * @param email absent for someone who uses registers with a PIN only
   * @param status INVITED until they set their first password; DEACTIVATED once turned off
   * @param version send it back as If-Match to change them
   */
  record UserAccountView(
      UUID id,
      String fullName,
      String email,
      UserAccount.Status status,
      boolean mfaEnabled,
      List<HeldRoleView> roles,
      long version) {

    static UserAccountView of(Person person) {
      UserAccount account = person.account();
      return new UserAccountView(
          account.id(),
          account.fullName(),
          account.email(),
          account.status(),
          account.mfaEnabled(),
          person.roles().stream().map(UserAccountView::role).toList(),
          account.version());
    }

    private static HeldRoleView role(HeldRole held) {
      return new HeldRoleView(held.roleId(), held.roleName(), held.branchId());
    }
  }
}
