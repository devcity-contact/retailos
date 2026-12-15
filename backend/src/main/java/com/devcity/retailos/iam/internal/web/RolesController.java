package com.devcity.retailos.iam.internal.web;

import com.devcity.retailos.iam.Permission;
import com.devcity.retailos.iam.internal.model.Role;
import com.devcity.retailos.iam.internal.service.RoleService;
import com.devcity.retailos.platform.web.ETags;
import com.devcity.retailos.platform.web.ExpectedVersion;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The shop's roles, for the role editor on screen A-82 (AUTZ-02, ../Doc/security.html#rbac).
 *
 * <ul>
 *   <li>{@code GET /api/v1/roles}: for anyone who manages users somewhere, since a branch manager
 *       picks roles when inviting staff to their branch.
 *   <li>{@code POST} and {@code PUT /api/v1/roles/{id}}: for whoever manages users in every branch,
 *       usually the owner. A role grants only permissions its maker holds in every branch; built-in
 *       roles are copied, never changed ({@code 409 AUTH-011}).
 * </ul>
 */
@RestController
class RolesController {

  private final RoleService roles;

  RolesController(RoleService roles) {
    this.roles = roles;
  }

  @GetMapping(path = "/api/v1/roles", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("hasPermission('any', 'user.manage')")
  public List<RoleView> roles() {
    return roles.roles().stream().map(RoleView::of).toList();
  }

  @PostMapping(
      path = "/api/v1/roles",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("hasPermission('*', 'user.manage')")
  @ResponseStatus(HttpStatus.CREATED)
  public ResponseEntity<RoleView> create(
      @AuthenticationPrincipal SignedInUser user, @Valid @RequestBody RoleRequest request) {
    Role role = roles.create(user.userId(), request.name(), request.permissions());
    return ResponseEntity.created(URI.create("/api/v1/roles/" + role.id()))
        .eTag(ETags.of(role.version()))
        .body(RoleView.of(role));
  }

  @PutMapping(
      path = "/api/v1/roles/{id}",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("hasPermission('*', 'user.manage')")
  public ResponseEntity<RoleView> change(
      @AuthenticationPrincipal SignedInUser user,
      @PathVariable UUID id,
      @RequestHeader(HttpHeaders.IF_MATCH) ExpectedVersion expected,
      @Valid @RequestBody RoleRequest request) {
    Role role = roles.change(user.userId(), id, expected, request.name(), request.permissions());
    return ETags.ok(RoleView.of(role), role.version());
  }

  /**
   * A role to make, or what a custom role becomes.
   *
   * @param name unique in the shop, ignoring case
   * @param permissions what it grants, at least one; each only once
   */
  record RoleRequest(
      @NotBlank @Size(max = 60) String name,
      @NotNull @Size(min = 1, max = 100) List<@NotNull Permission> permissions) {}

  /**
   * One role.
   *
   * @param builtIn one of the six the system gives every shop: copied, never changed
   * @param permissions what it grants, in the catalog's order
   * @param version send it back as If-Match to change the role
   */
  record RoleView(
      UUID id, String name, boolean builtIn, List<Permission> permissions, long version) {

    static RoleView of(Role role) {
      return new RoleView(
          role.id(), role.name(), role.builtIn(), role.permissions(), role.version());
    }
  }
}
