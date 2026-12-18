package com.devcity.retailos.tenancy.internal.repository;

import com.devcity.retailos.tenancy.internal.model.ReceiptSettings;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The current shop's receipt settings (BIZ-03, dd:receipt_settings): one row, made the first time
 * an owner saves. Each query names the shop the transaction is set to as well as relying on
 * row-level security (TNT-02).
 */
@Repository
public class ReceiptSettingsRepository {

  /** The shop the transaction is set to; null, matching nothing, without one. */
  private static final String CURRENT_SHOP =
      "nullif(current_setting('app.tenant_id', true), '')::uuid";

  private final JdbcClient jdbc;

  public ReceiptSettingsRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** The current shop's settings; empty if it has never saved any. */
  public Optional<ReceiptSettings> settings() {
    return jdbc.sql(
            """
            select header_line1, header_line2, phone, return_policy, footer,
                   print_logo, print_cashier, print_vat_breakdown, print_barcode, print_qr,
                   languages, paper_width, tax_invoice_paper, version
              from receipt_settings
             where tenant_id = %s
            """
                .formatted(CURRENT_SHOP))
        .query(ReceiptSettings.class)
        .optional();
  }

  /**
   * Saves the current shop's first settings, at version 1.
   *
   * @return false if it has some already, saved meanwhile
   */
  public boolean create(ReceiptSettings settings, UUID by) {
    return jdbc.sql(
                """
                insert into receipt_settings (tenant_id, header_line1, header_line2, phone,
                       return_policy, footer, print_logo, print_cashier, print_vat_breakdown,
                       print_barcode, print_qr, languages, paper_width, tax_invoice_paper,
                       created_by, version)
                values (%s, :line1, :line2, :phone, :policy, :footer, :logo, :cashier, :vat,
                       :barcode, :qr, :languages, :width, :invoice, :by, 1)
                on conflict (tenant_id) do nothing
                """
                    .formatted(CURRENT_SHOP))
            .params(params(settings, by))
            .update()
        > 0;
  }

  /**
   * Changes the current shop's settings if they are still at the version the caller read.
   *
   * @return false if they changed meanwhile
   */
  public boolean change(long version, ReceiptSettings settings, UUID by) {
    return jdbc.sql(
                """
                update receipt_settings
                   set header_line1 = :line1, header_line2 = :line2, phone = :phone,
                       return_policy = :policy, footer = :footer, print_logo = :logo,
                       print_cashier = :cashier, print_vat_breakdown = :vat,
                       print_barcode = :barcode, print_qr = :qr, languages = :languages,
                       paper_width = :width, tax_invoice_paper = :invoice,
                       version = version + 1, updated_at = now(), updated_by = :by
                 where tenant_id = %s and version = :version
                """
                    .formatted(CURRENT_SHOP))
            .params(params(settings, by))
            .param("version", version)
            .update()
        > 0;
  }

  private static Map<String, Object> params(ReceiptSettings settings, UUID by) {
    Map<String, Object> params = new HashMap<>();
    params.put("line1", settings.headerLine1());
    params.put("line2", settings.headerLine2());
    params.put("phone", settings.phone());
    params.put("policy", settings.returnPolicy());
    params.put("footer", settings.footer());
    params.put("logo", settings.printLogo());
    params.put("cashier", settings.printCashier());
    params.put("vat", settings.printVatBreakdown());
    params.put("barcode", settings.printBarcode());
    params.put("qr", settings.printQr());
    params.put("languages", settings.languages());
    params.put("width", settings.paperWidth());
    params.put("invoice", settings.taxInvoicePaper());
    params.put("by", by);
    return params;
  }
}
