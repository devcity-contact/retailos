package com.devcity.retailos.tenancy.internal.model;

import java.time.Instant;

/**
 * One onboarding step and how far it got (BIZ-04).
 *
 * @param status PENDING, DONE or SKIPPED
 * @param at when it was done or skipped; {@code null} while pending
 */
public record StepProgress(OnboardingStep step, String status, Instant at) {}
