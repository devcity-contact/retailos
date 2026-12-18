package com.devcity.retailos.tenancy.internal.model;

import static com.devcity.retailos.tenancy.PlanFeature.AUDIT_VIEWER;
import static com.devcity.retailos.tenancy.PlanFeature.CUSTOM_ROLES;

import com.devcity.retailos.tenancy.PlanFeature;
import com.devcity.retailos.tenancy.PlanLimit;
import java.util.EnumSet;
import java.util.Set;

/**
 * The plan catalog (BIZ-06, ../Doc/plans.html#compare): each plan's limits and features. A limit of
 * {@code null} is unlimited. The names are {@code tenant.plan}'s values.
 */
public enum Plan {
  /** One phone or tablet at a small shop. */
  LITE(1, 1, 2, 2_000, Modules.NONE, EnumSet.noneOf(PlanFeature.class)),
  /** One shop with a counter PC. */
  STARTER(1, 2, 5, null, Modules.ADD_ON, Plan.starter()),
  /** Busy shops and small chains. */
  BUSINESS(5, 3, 25, null, Modules.ADD_ON, Plan.business()),
  /** Chains, pharmacy groups and supermarkets. */
  ENTERPRISE(null, null, null, null, Modules.INCLUDED, EnumSet.allOf(PlanFeature.class));

  /** Whether a plan can have the industry modules (pharmacy, grocery). */
  public enum Modules {
    /** Not sold with this plan. */
    NONE,
    /** Sold on top of the plan, per branch. */
    ADD_ON,
    /** Part of the plan. */
    INCLUDED
  }

  private final Integer branches;
  private final Integer registersPerBranch;
  private final Integer users;
  private final Integer products;
  private final Modules modules;
  private final Set<PlanFeature> features;

  Plan(
      Integer branches,
      Integer registersPerBranch,
      Integer users,
      Integer products,
      Modules modules,
      Set<PlanFeature> features) {
    this.branches = branches;
    this.registersPerBranch = registersPerBranch;
    this.users = users;
    this.products = products;
    this.modules = modules;
    this.features = Set.copyOf(features);
  }

  /**
   * How many of {@code limit} the plan allows; {@code null} for unlimited. For {@link
   * PlanLimit#REGISTERS} it is per branch, before any extra registers bought.
   */
  public Integer allows(PlanLimit limit) {
    return switch (limit) {
      case BRANCHES -> branches;
      case REGISTERS -> registersPerBranch;
      case USERS -> users;
      case PRODUCTS -> products;
    };
  }

  public Modules modules() {
    return modules;
  }

  public Set<PlanFeature> features() {
    return features;
  }

  public boolean includes(PlanFeature feature) {
    return features.contains(feature);
  }

  private static Set<PlanFeature> starter() {
    Set<PlanFeature> features = EnumSet.allOf(PlanFeature.class);
    features.removeAll(Set.of(CUSTOM_ROLES, AUDIT_VIEWER));
    return features;
  }

  private static Set<PlanFeature> business() {
    return EnumSet.allOf(PlanFeature.class);
  }
}
