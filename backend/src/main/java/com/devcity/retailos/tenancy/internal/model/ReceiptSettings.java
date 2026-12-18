package com.devcity.retailos.tenancy.internal.model;

/**
 * How the shop's receipts look (BIZ-03, dd:receipt_settings, screen A-84).
 *
 * @param headerLine1 the first line at the top; {@code null} prints the business name
 * @param headerLine2 the second; {@code null} prints the branch's address
 * @param languages EN, EN_SI, EN_TA or ALL: the languages product names and the footer print in
 * @param paperWidth 80 or 58 (mm)
 * @param taxInvoicePaper A4 (office printer) or 80 (receipt printer)
 * @param version the row's version, the ETag a change sends back as If-Match; 0 before the first
 *     save
 */
public record ReceiptSettings(
    String headerLine1,
    String headerLine2,
    String phone,
    String returnPolicy,
    String footer,
    boolean printLogo,
    boolean printCashier,
    boolean printVatBreakdown,
    boolean printBarcode,
    boolean printQr,
    String languages,
    int paperWidth,
    String taxInvoicePaper,
    long version) {

  /** What a shop has until an owner first saves its settings: as the table's defaults (V20). */
  public static final ReceiptSettings DEFAULTS =
      new ReceiptSettings(
          null, null, null, null, null, true, true, true, true, false, "EN", 80, "A4", 0);
}
