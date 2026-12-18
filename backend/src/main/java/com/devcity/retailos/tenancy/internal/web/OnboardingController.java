package com.devcity.retailos.tenancy.internal.web;

import com.devcity.retailos.platform.web.NotVersioned;
import com.devcity.retailos.platform.web.RequestContext;
import com.devcity.retailos.tenancy.internal.model.OnboardingStep;
import com.devcity.retailos.tenancy.internal.model.StepProgress;
import com.devcity.retailos.tenancy.internal.service.OnboardingService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.Instant;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Onboarding progress, for the wizard on screen A-05 (BIZ-04). The owner ({@code tenant.settings}
 * in every branch) sees which steps are left and records each as done or skipped, after saving its
 * data through that step's own endpoint.
 */
@RestController
class OnboardingController {

  private final OnboardingService onboarding;

  OnboardingController(OnboardingService onboarding) {
    this.onboarding = onboarding;
  }

  @GetMapping(path = "/api/v1/onboarding", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("hasPermission('*', 'tenant.settings')")
  public OnboardingView getOnboarding() {
    return OnboardingView.of(onboarding.progress());
  }

  /** Saving a step again replaces its status. */
  @PutMapping(
      path = "/api/v1/onboarding/{step}",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("hasPermission('*', 'tenant.settings')")
  @NotVersioned(
      "A step's status replaces the old one whole: the same step recorded twice changes nothing,"
          + " and each step's data has its own versioned endpoint")
  public OnboardingView recordStep(
      @PathVariable OnboardingStep step, @Valid @RequestBody StepChange request) {
    return OnboardingView.of(
        onboarding.record(
            RequestContext.current().map(RequestContext::userId).orElse(null),
            step,
            request.status()));
  }

  /**
   * How a step ended.
   *
   * @param status DONE or SKIPPED
   */
  record StepChange(@NotNull @Pattern(regexp = "DONE|SKIPPED") String status) {}

  /**
   * One step.
   *
   * @param step BUSINESS, TAX, BRANCH, REGISTER, PRODUCTS or STAFF
   * @param status PENDING, DONE or SKIPPED
   * @param at when it was done or skipped; absent while pending
   */
  record StepView(String step, String status, Instant at) {}

  /**
   * The wizard's progress.
   *
   * @param steps every step, in the wizard's order
   * @param next the first step still pending; absent when none is
   * @param finished every step is done or skipped
   */
  record OnboardingView(List<StepView> steps, String next, boolean finished) {

    static OnboardingView of(List<StepProgress> progress) {
      List<StepView> steps =
          progress.stream().map(p -> new StepView(p.step().name(), p.status(), p.at())).toList();
      String next =
          progress.stream()
              .filter(p -> OnboardingService.PENDING.equals(p.status()))
              .map(p -> p.step().name())
              .findFirst()
              .orElse(null);
      return new OnboardingView(steps, next, next == null);
    }
  }
}
