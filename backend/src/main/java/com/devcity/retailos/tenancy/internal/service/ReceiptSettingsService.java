package com.devcity.retailos.tenancy.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.platform.error.CommonError;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.web.ExpectedVersion;
import com.devcity.retailos.platform.web.RequestContext;
import com.devcity.retailos.tenancy.internal.model.ReceiptSettings;
import com.devcity.retailos.tenancy.internal.repository.ReceiptSettingsRepository;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The shop's receipt settings, for screen A-84 (BIZ-03): header, footer, what to print, languages
 * and paper. A shop has the defaults, at version 0, until an owner first saves.
 */
@Service
public class ReceiptSettingsService {

  private final ReceiptSettingsRepository settings;
  private final AuditApi audit;

  public ReceiptSettingsService(ReceiptSettingsRepository settings, AuditApi audit) {
    this.settings = settings;
    this.audit = audit;
  }

  /** The current shop's settings, or the defaults if it has never saved any. */
  @Transactional(readOnly = true)
  public ReceiptSettings settings() {
    return settings.settings().orElse(ReceiptSettings.DEFAULTS);
  }

  /**
   * Replaces the current shop's settings, audited with what they were and became. Blank text lines
   * are stored as nothing; the change's own version is ignored.
   *
   * @throws DomainException {@code 412 REQ-006} if someone changed them since {@code expected}
   */
  @Transactional
  public ReceiptSettings change(UUID by, ExpectedVersion expected, ReceiptSettings change) {
    ReceiptSettings before = settings();
    expected.check(before.version());
    ReceiptSettings cleaned =
        new ReceiptSettings(
            blankless(change.headerLine1()),
            blankless(change.headerLine2()),
            blankless(change.phone()),
            blankless(change.returnPolicy()),
            blankless(change.footer()),
            change.printLogo(),
            change.printCashier(),
            change.printVatBreakdown(),
            change.printBarcode(),
            change.printQr(),
            change.languages(),
            change.paperWidth(),
            change.taxInvoicePaper(),
            before.version());
    boolean saved =
        before.version() == 0
            ? settings.create(cleaned, by)
            : settings.change(expected.version(), cleaned, by);
    if (!saved) {
      throw new DomainException(CommonError.CHANGED);
    }
    ReceiptSettings after = settings();
    audit.record(
        AuditEntry.of("receipt_settings.changed", "tenant", currentShop())
            .before(state(before))
            .after(state(after)));
    return after;
  }

  private static UUID currentShop() {
    return RequestContext.current().map(RequestContext::tenantId).orElseThrow();
  }

  private static Map<String, Object> state(ReceiptSettings s) {
    Map<String, Object> state = new LinkedHashMap<>();
    state.put("headerLine1", text(s.headerLine1()));
    state.put("headerLine2", text(s.headerLine2()));
    state.put("phone", text(s.phone()));
    state.put("returnPolicy", text(s.returnPolicy()));
    state.put("footer", text(s.footer()));
    state.put("printLogo", s.printLogo());
    state.put("printCashier", s.printCashier());
    state.put("printVatBreakdown", s.printVatBreakdown());
    state.put("printBarcode", s.printBarcode());
    state.put("printQr", s.printQr());
    state.put("languages", s.languages());
    state.put("paperWidth", s.paperWidth());
    state.put("taxInvoicePaper", s.taxInvoicePaper());
    return state;
  }

  private static String text(String value) {
    return value == null ? "" : value;
  }

  private static String blankless(String text) {
    return text == null || text.isBlank() ? null : text.strip();
  }
}
