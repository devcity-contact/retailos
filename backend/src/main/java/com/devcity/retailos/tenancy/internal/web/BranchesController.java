package com.devcity.retailos.tenancy.internal.web;

import com.devcity.retailos.platform.web.ETags;
import com.devcity.retailos.platform.web.ExpectedVersion;
import com.devcity.retailos.platform.web.RequestContext;
import com.devcity.retailos.tenancy.internal.model.Branch;
import com.devcity.retailos.tenancy.internal.model.Register;
import com.devcity.retailos.tenancy.internal.service.BranchService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PostFilter;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The shop's branches and registers, for screen A-81 (DEVC-01). An owner ({@code tenant.settings}
 * in every branch) sees and changes all of them; someone who manages devices sees the branches they
 * do it in and runs their registers. Codes never change once set: they are part of every receipt
 * number (INV-06).
 */
@RestController
class BranchesController {

  private final BranchService branches;

  BranchesController(BranchService branches) {
    this.branches = branches;
  }

  @GetMapping(path = "/api/v1/branches", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("hasPermission('*', 'tenant.settings') or hasPermission('any', 'device.manage')")
  @PostFilter(
      "hasPermission('*', 'tenant.settings') or hasPermission(filterObject.id(), 'device.manage')")
  public List<ShopBranchView> listBranches() {
    return new ArrayList<>(branches.branches().stream().map(ShopBranchView::of).toList());
  }

  @PostMapping(
      path = "/api/v1/branches",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("hasPermission('*', 'tenant.settings')")
  @ResponseStatus(HttpStatus.CREATED)
  public ResponseEntity<ShopBranchView> addBranch(@Valid @RequestBody NewBranch request) {
    Branch made =
        branches.addBranch(
            actor(), request.code(), request.name(), request.address(), request.phone());
    return ResponseEntity.created(URI.create("/api/v1/branches/" + made.id()))
        .eTag(ETags.of(made.version()))
        .body(ShopBranchView.of(made));
  }

  @PutMapping(
      path = "/api/v1/branches/{id}",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("hasPermission('*', 'tenant.settings')")
  public ResponseEntity<ShopBranchView> changeBranch(
      @PathVariable UUID id,
      @RequestHeader(HttpHeaders.IF_MATCH) ExpectedVersion expected,
      @Valid @RequestBody BranchChange request) {
    Branch changed =
        branches.changeBranch(
            actor(), id, expected, request.name(), request.address(), request.phone());
    return ETags.ok(ShopBranchView.of(changed), changed.version());
  }

  @GetMapping(path = "/api/v1/branches/{id}/registers", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("hasPermission('*', 'tenant.settings') or hasPermission(#id, 'device.manage')")
  public List<RegisterView> listRegisters(@PathVariable UUID id) {
    return branches.registers(id).stream().map(RegisterView::of).toList();
  }

  @PostMapping(
      path = "/api/v1/branches/{id}/registers",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("hasPermission(#id, 'device.manage')")
  @ResponseStatus(HttpStatus.CREATED)
  public ResponseEntity<RegisterView> addRegister(
      @PathVariable UUID id, @Valid @RequestBody NewRegister request) {
    Register made = branches.addRegister(actor(), id, request.code(), request.name());
    return ResponseEntity.created(URI.create("/api/v1/registers/" + made.id()))
        .eTag(ETags.of(made.version()))
        .body(RegisterView.of(made));
  }

  /** Checked again in the service against the register's own branch, once it is found. */
  @PutMapping(
      path = "/api/v1/registers/{id}",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("hasPermission('any', 'device.manage')")
  public ResponseEntity<RegisterView> changeRegister(
      @PathVariable UUID id,
      @RequestHeader(HttpHeaders.IF_MATCH) ExpectedVersion expected,
      @Valid @RequestBody RegisterChange request) {
    Register changed =
        branches.changeRegister(
            actor(), branches.branchOf(id), id, expected, request.name(), request.active());
    return ETags.ok(RegisterView.of(changed), changed.version());
  }

  private static UUID actor() {
    return RequestContext.current().map(RequestContext::userId).orElse(null);
  }

  static final String CODE = "[A-Z0-9]{2,12}";

  /**
   * A new branch.
   *
   * @param code 2 to 12 capital letters and digits, e.g. CMB01; it never changes
   */
  record NewBranch(
      @NotBlank @Pattern(regexp = CODE) String code,
      @NotBlank @Size(max = 100) String name,
      @Size(max = 300) String address,
      @Size(max = 30) String phone) {}

  /** What a branch becomes; its code never changes. */
  record BranchChange(
      @NotBlank @Size(max = 100) String name,
      @Size(max = 300) String address,
      @Size(max = 30) String phone) {}

  /**
   * A new register.
   *
   * @param code 2 to 12 capital letters and digits, e.g. R01, unique in its branch; it never
   *     changes
   */
  record NewRegister(@NotBlank @Pattern(regexp = CODE) String code, @Size(max = 60) String name) {}

  /**
   * What a register becomes.
   *
   * @param active false to deactivate it
   */
  record RegisterChange(@Size(max = 60) String name, @NotNull Boolean active) {}

  /**
   * One branch.
   *
   * @param timeZone the shop's, where business dates are worked out
   * @param version send it back as If-Match to change the branch
   */
  record ShopBranchView(
      UUID id,
      String code,
      String name,
      String address,
      String phone,
      String timeZone,
      long version) {

    static ShopBranchView of(Branch branch) {
      return new ShopBranchView(
          branch.id(),
          branch.code(),
          branch.name(),
          branch.address(),
          branch.phone(),
          branch.timeZone(),
          branch.version());
    }
  }

  /**
   * One register.
   *
   * @param version send it back as If-Match to change the register
   */
  record RegisterView(
      UUID id, UUID branchId, String code, String name, boolean active, long version) {

    static RegisterView of(Register register) {
      return new RegisterView(
          register.id(),
          register.branchId(),
          register.code(),
          register.name(),
          register.active(),
          register.version());
    }
  }
}
