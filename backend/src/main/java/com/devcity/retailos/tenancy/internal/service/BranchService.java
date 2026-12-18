package com.devcity.retailos.tenancy.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.platform.error.CommonError;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.error.InvalidField;
import com.devcity.retailos.platform.error.InvalidRequestException;
import com.devcity.retailos.platform.web.ExpectedVersion;
import com.devcity.retailos.tenancy.PlanLimit;
import com.devcity.retailos.tenancy.internal.model.Branch;
import com.devcity.retailos.tenancy.internal.model.Register;
import com.devcity.retailos.tenancy.internal.repository.BranchRepository;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The shop's branches and registers (DEVC-01, screen A-81). Their codes are part of every receipt
 * number ({branch}-{register}-{seq}, INV-06), so they are set once and never change. Who may do
 * what is checked on the endpoints with {@code @PreAuthorize}; changing a register, whose branch
 * the endpoint doesn't know, is checked here once the register is found.
 */
@Service
public class BranchService {

  private final BranchRepository branches;
  private final PlanService plans;
  private final AuditApi audit;

  public BranchService(BranchRepository branches, PlanService plans, AuditApi audit) {
    this.branches = branches;
    this.plans = plans;
    this.audit = audit;
  }

  @Transactional(readOnly = true)
  public List<Branch> branches() {
    return branches.branches();
  }

  /**
   * @throws InvalidRequestException {@code CODE_TAKEN} on {@code code}
   * @throws DomainException {@code 403 PLAN-001} over the plan's branches
   */
  @Transactional
  public Branch addBranch(UUID by, String code, String name, String address, String phone) {
    plans.requireRoomFor(PlanLimit.BRANCHES);
    UUID id;
    try {
      id = branches.createBranch(code, name.strip(), blankless(address), blankless(phone), by);
    } catch (DuplicateKeyException e) {
      throw new InvalidRequestException("code", InvalidField.CODE_TAKEN);
    }
    Branch made = branches.branch(id).orElseThrow();
    audit.record(AuditEntry.of("branch.created", "branch", id).after(state(made)));
    return made;
  }

  /**
   * @throws DomainException {@code 404 REQ-001}, {@code 412 REQ-006}
   */
  @Transactional
  public Branch changeBranch(
      UUID by, UUID id, ExpectedVersion expected, String name, String address, String phone) {
    Branch before =
        branches.branch(id).orElseThrow(() -> new DomainException(CommonError.NOT_FOUND));
    expected.check(before.version());
    if (!branches.changeBranch(
        id, expected.version(), name.strip(), blankless(address), blankless(phone), by)) {
      throw new DomainException(CommonError.CHANGED);
    }
    Branch after = branches.branch(id).orElseThrow();
    audit.record(
        AuditEntry.of("branch.changed", "branch", id).before(state(before)).after(state(after)));
    return after;
  }

  /**
   * @throws DomainException {@code 404 REQ-001} for a branch the shop doesn't have
   */
  @Transactional(readOnly = true)
  public List<Register> registers(UUID branchId) {
    branches.branch(branchId).orElseThrow(() -> new DomainException(CommonError.NOT_FOUND));
    return branches.registers(branchId);
  }

  /**
   * @throws DomainException {@code 404 REQ-001} for a branch the shop doesn't have
   * @throws InvalidRequestException {@code CODE_TAKEN} on {@code code}, in this branch
   * @throws DomainException {@code 403 PLAN-001} over the plan's registers
   */
  @Transactional
  public Register addRegister(UUID by, UUID branchId, String code, String name) {
    branches.branch(branchId).orElseThrow(() -> new DomainException(CommonError.NOT_FOUND));
    plans.requireRoomForRegister(branchId);
    UUID id;
    try {
      id = branches.createRegister(branchId, code, blankless(name), by);
    } catch (DuplicateKeyException e) {
      throw new InvalidRequestException("code", InvalidField.CODE_TAKEN);
    }
    Register made = branches.register(id).orElseThrow();
    audit.record(AuditEntry.of("register.created", "register", id).after(state(made)));
    return made;
  }

  /**
   * The branch a register belongs to, so its change can be checked against that branch.
   *
   * @throws DomainException {@code 404 REQ-001} for a register the shop doesn't have
   */
  @Transactional(readOnly = true)
  public UUID branchOf(UUID registerId) {
    return branches
        .register(registerId)
        .map(Register::branchId)
        .orElseThrow(() -> new DomainException(CommonError.NOT_FOUND));
  }

  /**
   * Renames a register of the branch and turns it on or off.
   *
   * @throws DomainException {@code 404 REQ-001}, {@code 412 REQ-006}, or {@code 403 PLAN-001}
   *     turning one on over the plan's registers
   */
  @Transactional
  @PreAuthorize("hasPermission(#branchId, 'device.manage')")
  public Register changeRegister(
      UUID by, UUID branchId, UUID id, ExpectedVersion expected, String name, boolean active) {
    Register before =
        branches
            .register(id)
            .filter(register -> register.branchId().equals(branchId))
            .orElseThrow(() -> new DomainException(CommonError.NOT_FOUND));
    expected.check(before.version());
    if (active && !before.active()) {
      plans.requireRoomForRegister(branchId);
    }
    if (!branches.changeRegister(id, expected.version(), blankless(name), active, by)) {
      throw new DomainException(CommonError.CHANGED);
    }
    Register after = branches.register(id).orElseThrow();
    audit.record(
        AuditEntry.of("register.changed", "register", id)
            .before(state(before))
            .after(state(after)));
    return after;
  }

  private static Map<String, Object> state(Branch branch) {
    return Map.of("code", branch.code(), "name", branch.name());
  }

  private static Map<String, Object> state(Register register) {
    return Map.of(
        "code",
        register.code(),
        "name",
        register.name() == null ? "" : register.name(),
        "active",
        register.active());
  }

  private static String blankless(String text) {
    return text == null || text.isBlank() ? null : text.strip();
  }
}
