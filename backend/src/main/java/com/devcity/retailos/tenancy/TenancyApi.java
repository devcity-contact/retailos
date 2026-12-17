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
