package com.devcity.retailos.tenancy.internal.model;

/**
 * The optional industry modules a shop can switch on (BIZ-05, dd:tenant_module). Each name is the
 * {@code module_key} stored for it, and the key {@code TenancyApi.moduleEnabled} is asked with.
 * Their features come in Release 2; they are sold as add-ons, included in the Enterprise plan.
 */
public enum IndustryModule {
  /** Drug information, prescriptions and the controlled-drug register. */
  PHARMACY,
  /** PLU codes, scale barcodes and shelf labels. */
  GROCERY
}
