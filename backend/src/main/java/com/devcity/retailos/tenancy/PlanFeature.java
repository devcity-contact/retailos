package com.devcity.retailos.tenancy;

/**
 * The built features that not every plan includes (BIZ-06, ../Doc/plans.html#compare). Features
 * every plan has, and those not built yet, aren't listed: a plan never shows a feature before it is
 * built.
 */
public enum PlanFeature {
  /** Batches, expiry dates, FEFO, expiry alerts and recalls. */
  BATCHES,
  /** Full and cycle stock counts. */
  STOCK_COUNTS,
  /** Goods receiving with a GS1 scan. */
  GS1_RECEIVING,
  /** Profit, stock valuation, expiry and credit ageing reports. */
  PROFIT_REPORTS,
  /** Tax invoices, credit and debit notes, the VAT report. */
  TAX_INVOICES,
  /** CSV and Excel export of any report. */
  REPORT_EXPORT,
  /** Registers on Windows; every plan has Android ones. */
  WINDOWS_REGISTER,
  /** USB and Bluetooth scanners, cash drawers and label scales; every plan has a printer. */
  WIRED_HARDWARE,
  /** Custom roles, and roles limited to one branch (branch managers). */
  CUSTOM_ROLES,
  /** The audit log viewer; the log itself is recorded on every plan. */
  AUDIT_VIEWER
}
