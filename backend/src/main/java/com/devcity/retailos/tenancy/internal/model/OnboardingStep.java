package com.devcity.retailos.tenancy.internal.model;

/**
 * The onboarding wizard's steps, in the order it shows them (BIZ-04, screen A-05). Each step's data
 * is saved through its own endpoint; the wizard then records the step as done or skipped.
 */
public enum OnboardingStep {
  /** The business's name and phone: {@code PUT /api/v1/tenant}. */
  BUSINESS,
  /** VAT registration: the VAT number, {@code PUT /api/v1/tenant}. */
  TAX,
  /** The first branch's name and address: {@code PUT /api/v1/branches/{id}}. */
  BRANCH,
  /** The first register and its enrollment code. */
  REGISTER,
  /** Importing products, a sample catalogue, or later. */
  PRODUCTS,
  /** Inviting staff: {@code POST /api/v1/users}. */
  STAFF
}
