package com.devcity.retailos.tenancy.internal.web;

import com.devcity.retailos.tenancy.PlanFeature;
import com.devcity.retailos.tenancy.PlanLimit;
import com.devcity.retailos.tenancy.internal.model.Billing;
import com.devcity.retailos.tenancy.internal.service.PlanService;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The shop's plan, its limits and what it uses of them, for the plan card on screen A-80 (BIZ-06).
 * The admin app shows an upgrade message before a limit is hit, for the people who add what the
 * limits count: branches, registers and users.
 */
@RestController
class PlanController {

  private final PlanService plans;

  PlanController(PlanService plans) {
    this.plans = plans;
  }

  @GetMapping(path = "/api/v1/tenant/plan", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize(
      "hasPermission('*', 'tenant.settings') or hasPermission('any', 'user.manage')"
          + " or hasPermission('any', 'device.manage')")
  public PlanView getPlan() {
    PlanService.Summary summary = plans.summary();
    return new PlanView(
        summary.state().plan(),
        summary.effective().name(),
        summary.state().status(),
        summary.state().paidUntil(),
        "TRIAL".equals(summary.state().status()) ? summary.state().paidUntil() : null,
        "GRACE".equals(summary.state().status()) && summary.state().paidUntil() != null
            ? Billing.graceEnd(summary.state().paidUntil())
            : null,
        summary.effective().modules().name(),
        summary.addOns(),
        new Limits(
            limit(summary, PlanLimit.BRANCHES),
            limit(summary, PlanLimit.REGISTERS),
            limit(summary, PlanLimit.USERS),
            limit(summary, PlanLimit.PRODUCTS)),
        summary.effective().allows(PlanLimit.REGISTERS),
        summary.state().extraRegisters(),
        summary.effective().features().stream().sorted().map(PlanFeature::name).toList());
  }

  private static LimitView limit(PlanService.Summary summary, PlanLimit limit) {
    PlanService.Usage usage = summary.usage().get(limit);
    return new LimitView(usage.allowed(), usage.used());
  }

  /**
   * The shop's plan.
   *
   * @param plan LITE, STARTER, BUSINESS or ENTERPRISE: paid for, or picked for after the trial
   * @param effectivePlan the plan whose limits and features apply now: BUSINESS while on trial
   * @param status TRIAL, ACTIVE, GRACE, LOCKED or SUSPENDED
   * @param paidUntil the end of the trial or of the paid period; absent if not set
   * @param trialEndsOn the trial's last day, while on trial (BIZ-07)
   * @param graceEndsOn the last day before the shop is locked, while in grace: for the banner
   * @param modules whether the plan can have industry modules: NONE, ADD_ON or INCLUDED
   * @param addOns the industry modules switched on, e.g. PHARMACY
   * @param limits each limit and its use
   * @param registersPerBranch the registers each branch includes; absent for unlimited
   * @param extraRegisters registers bought on top, usable in any branch
   * @param features the built features the plan includes that not every plan does, e.g. BATCHES
   */
  record PlanView(
      String plan,
      String effectivePlan,
      String status,
      LocalDate paidUntil,
      LocalDate trialEndsOn,
      LocalDate graceEndsOn,
      String modules,
      List<String> addOns,
      Limits limits,
      Integer registersPerBranch,
      int extraRegisters,
      List<String> features) {}

  /**
   * The plan's limits.
   *
   * @param branches branches that aren't archived
   * @param registers active registers in the whole shop
   * @param users people whose accounts are on
   * @param products products that aren't archived
   */
  record Limits(LimitView branches, LimitView registers, LimitView users, LimitView products) {}

  /**
   * One limit.
   *
   * @param allowed how many the plan allows; absent for unlimited
   * @param used how many the shop has; absent while nothing counts them (products, until CATL-03)
   */
  record LimitView(Integer allowed, Long used) {}
}
