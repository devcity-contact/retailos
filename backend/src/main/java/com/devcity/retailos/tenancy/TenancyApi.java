package com.devcity.retailos.tenancy;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * What other modules may ask about the current shop (INV-08): the shop is the one in the {@code
 * RequestContext}, and row-level security lets a transaction see no other (INV-01). Each method
 * runs in its own read-only transaction, or joins the caller's.
 */
public interface TenancyApi {

  /** The current shop's status (TNT-04); empty without a shop, or for a shop that doesn't exist. */
  Optional<TenantStatus> status();

  /**
   * Checks a register of the current shop may open a new shift (BIZ-07): not while the shop is
   * locked after its grace period. A shift already open is never stopped.
   *
   * @throws com.devcity.retailos.platform.error.DomainException {@code 403 TEN-002} for a locked
   *     shop
   */
  void requireCanOpenShift();

  /** The current shop's legal name, as on its tax documents; empty without a shop. */
  Optional<String> name();

  /**
   * Whether the current shop has switched on an optional module (dd:tenant_module), such as {@code
   * PHARMACY} or {@code GROCERY}. Extensions check it before showing their screens or applying
   * their rules (TNT-04). {@code false} without a shop, and for a module the shop never switched
   * on.
   */
  boolean moduleEnabled(String moduleKey);

  /** The keys of the optional modules the current shop has switched on, e.g. {@code [PHARMACY]}. */
  Set<String> enabledModules();

  /**
   * Checks there is room in the current shop's plan for one more of {@code limit} (BIZ-06), before
   * adding it. Joins the caller's transaction, which must be able to write: it holds the shop until
   * that transaction ends, so two people adding at the same moment can't both take the last place.
   *
   * @param limit {@link PlanLimit#USERS} or {@link PlanLimit#PRODUCTS}: the module adding one
   *     counts them through {@link com.devcity.retailos.tenancy.spi.UsageCounter}
   * @throws com.devcity.retailos.platform.error.DomainException {@code 403 PLAN-001} when the plan
   *     allows no more
   */
  void requireRoomFor(PlanLimit limit);

  /**
   * Checks the current shop's plan includes the feature (BIZ-06), before using it: custom roles,
   * the audit log viewer, Windows registers. A shop on trial has Business's features.
   *
   * @throws com.devcity.retailos.platform.error.DomainException {@code 403 PLAN-001} when it
   *     doesn't
   */
  void requireFeature(PlanFeature feature);

  /**
   * Whether the branch is one of the current shop's, and not archived: a role can be given for it
   * (AUTZ-03). {@code false} without a shop, and for another shop's branch.
   */
  boolean branchOpen(UUID branchId);

  /**
   * The branch of one of the current shop's registers that is active (DEVC-02), for checking a
   * device change against that branch; empty for another shop's register, or a deactivated one.
   */
  Optional<UUID> activeRegisterBranch(UUID registerId);

  /**
   * One of the current shop's active registers, with its branch's code (DEVC-03); empty for another
   * shop's register, or a deactivated one.
   */
  Optional<RegisterSummary> activeRegister(UUID registerId);

  /**
   * The current shop's active registers, with their branches' codes (DEVC-08), for listing its
   * devices.
   */
  List<RegisterSummary> activeRegisters();
}
