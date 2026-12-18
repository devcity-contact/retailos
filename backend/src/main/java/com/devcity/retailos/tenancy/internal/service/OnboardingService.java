package com.devcity.retailos.tenancy.internal.service;

import com.devcity.retailos.tenancy.internal.model.OnboardingStep;
import com.devcity.retailos.tenancy.internal.model.StepProgress;
import com.devcity.retailos.tenancy.internal.repository.OnboardingRepository;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Onboarding progress, for the wizard on screen A-05 (BIZ-04): which steps the owner finished or
 * skipped, so they can stop and come back. Only the progress: each step's data is saved through its
 * own endpoint, so its rules apply once.
 */
@Service
public class OnboardingService {

  /** A step not yet done or skipped. */
  public static final String PENDING = "PENDING";

  private final OnboardingRepository steps;

  public OnboardingService(OnboardingRepository steps) {
    this.steps = steps;
  }

  /** Every step in the wizard's order, each PENDING, DONE or SKIPPED. */
  @Transactional(readOnly = true)
  public List<StepProgress> progress() {
    Map<OnboardingStep, StepProgress> recorded =
        steps.recorded().stream()
            .collect(Collectors.toMap(StepProgress::step, Function.identity()));
    return Arrays.stream(OnboardingStep.values())
        .map(step -> recorded.getOrDefault(step, new StepProgress(step, PENDING, null)))
        .toList();
  }

  /**
   * Records the step as done or skipped, replacing what it was.
   *
   * @param status DONE or SKIPPED
   * @return every step, as {@link #progress()}
   */
  @Transactional
  public List<StepProgress> record(UUID by, OnboardingStep step, String status) {
    steps.record(step, status, by);
    return progress();
  }
}
