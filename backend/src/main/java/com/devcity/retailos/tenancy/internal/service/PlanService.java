package com.devcity.retailos.tenancy.internal.service;

import com.devcity.retailos.platform.error.CommonError;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.tenancy.PlanFeature;
import com.devcity.retailos.tenancy.PlanLimit;
import com.devcity.retailos.tenancy.TenancyError;
import com.devcity.retailos.tenancy.internal.model.Plan;
import com.devcity.retailos.tenancy.internal.model.PlanState;
import com.devcity.retailos.tenancy.internal.repository.BranchRepository;
import com.devcity.retailos.tenancy.internal.repository.TenantRepository;
import com.devcity.retailos.tenancy.spi.UsageCounter;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The current shop's plan, its limits and what it uses of them (BIZ-06, ../Doc/plans.html). Over a
 * limit, after a downgrade say, nothing stops working: only adding one more is refused, with {@code
 * 403 PLAN-001}.
 */
@Service
public class PlanService {

  /** PLAN-001's detail for industry modules, after the limits' own (see {@link TenancyError}). */
  static final int MODULES = PlanLimit.values().length;

  private final TenantRepository tenants;
  private final BranchRepository branches;
  private final ObjectProvider<UsageCounter> counters;

  public PlanService(
      TenantRepository tenants, BranchRepository branches, ObjectProvider<UsageCounter> counters) {
    this.tenants = tenants;
    this.branches = branches;
    this.counters = counters;
  }

  /**
   * One limit and its use.
   *
   * @param allowed how many the plan allows; {@code null} for unlimited
   * @param used how many the shop has; {@code null} while nothing counts them yet
   */
  public record Usage(Integer allowed, Long used) {}

  /**
   * The plan and its use, for screen A-80.
   *
   * @param state the plan as stored
   * @param effective the plan whose limits and features apply now
   * @param addOns the industry modules switched on
   * @param usage each limit and its use; registers allowed in the whole shop
   */
  public record Summary(
      PlanState state, Plan effective, List<String> addOns, Map<PlanLimit, Usage> usage) {}

  /**
   * The current shop's plan and its use.
   *
   * @throws DomainException {@code 404 REQ-001} without a shop
   */
  @Transactional(readOnly = true)
  public Summary summary() {
    PlanState state = state(false);
    Plan plan = state.effective();
    Map<PlanLimit, Usage> usage = new EnumMap<>(PlanLimit.class);
    for (PlanLimit limit : PlanLimit.values()) {
      Integer allowed = plan.allows(limit);
      if (limit == PlanLimit.REGISTERS && allowed != null) {
        allowed = allowed * branches.openBranches() + state.extraRegisters();
      }
      usage.put(limit, new Usage(allowed, used(limit).orElse(null)));
    }
    return new Summary(
        state, plan, tenants.enabledModules().stream().sorted().toList(), Map.copyOf(usage));
  }

  /**
   * Checks there is room for one more branch, user or product, holding the shop until the caller's
   * transaction ends so two at the same moment can't both take the last place.
   *
   * @throws DomainException {@code 403 PLAN-001} when the plan allows no more
   * @throws IllegalArgumentException for registers, whose room depends on their branch: {@link
   *     #requireRoomForRegister}
   */
  @Transactional
  public void requireRoomFor(PlanLimit limit) {
    if (limit == PlanLimit.REGISTERS) {
      throw new IllegalArgumentException("A register's room depends on its branch");
    }
    Integer allowed = state(true).effective().allows(limit);
    if (allowed == null) {
      return;
    }
    long used =
        used(limit)
            .orElseThrow(() -> new IllegalStateException("Nothing counts the shop's " + limit));
    if (used >= allowed) {
      throw new DomainException(TenancyError.NOT_IN_PLAN, limit.ordinal(), allowed);
    }
  }

  /**
   * Checks there is room for one more active register in the branch: each branch has the plan's
   * included registers, and the extra ones bought are a pool any branch can use.
   *
   * @throws DomainException {@code 403 PLAN-001} when the plan allows no more
   */
  @Transactional
  public void requireRoomForRegister(UUID branchId) {
    PlanState state = state(true);
    Integer perBranch = state.effective().allows(PlanLimit.REGISTERS);
    if (perBranch == null) {
      return;
    }
    Map<UUID, Integer> registers = new HashMap<>(branches.activeRegistersByBranch());
    registers.merge(branchId, 1, Integer::sum);
    long beyondIncluded =
        registers.values().stream().mapToLong(count -> Math.max(0, count - perBranch)).sum();
    if (beyondIncluded > state.extraRegisters()) {
      throw new DomainException(TenancyError.NOT_IN_PLAN, PlanLimit.REGISTERS.ordinal(), perBranch);
    }
  }

  /**
   * Checks the plan includes the feature.
   *
   * @throws DomainException {@code 403 PLAN-001} when it doesn't, saying which
   */
  @Transactional(readOnly = true)
  public void requireFeature(PlanFeature feature) {
    if (!state(false).effective().includes(feature)) {
      int which =
          switch (feature) {
            case CUSTOM_ROLES -> MODULES + 1;
            case AUDIT_VIEWER -> MODULES + 2;
            case WINDOWS_REGISTER -> MODULES + 3;
            default -> MODULES + 4;
          };
      throw new DomainException(TenancyError.NOT_IN_PLAN, which, 0);
    }
  }

  /**
   * Checks the plan can have industry modules: they are an add-on, or included, on every plan but
   * Lite.
   *
   * @throws DomainException {@code 403 PLAN-001} on a plan without them
   */
  @Transactional(readOnly = true)
  public void requireModules() {
    if (state(false).effective().modules() == Plan.Modules.NONE) {
      throw new DomainException(TenancyError.NOT_IN_PLAN, MODULES, 0);
    }
  }

  private PlanState state(boolean hold) {
    return tenants.planState(hold).orElseThrow(() -> new DomainException(CommonError.NOT_FOUND));
  }

  private Optional<Long> used(PlanLimit limit) {
    return switch (limit) {
      case BRANCHES -> Optional.of((long) branches.openBranches());
      case REGISTERS ->
          Optional.of(
              branches.activeRegistersByBranch().values().stream()
                  .mapToLong(Integer::longValue)
                  .sum());
      case USERS, PRODUCTS ->
          counters
              .orderedStream()
              .filter(counter -> counter.limit() == limit)
              .findFirst()
              .map(UsageCounter::inUse);
    };
  }
}
