package com.devcity.retailos.tenancy.internal.web;

import com.devcity.retailos.platform.web.ETags;
import com.devcity.retailos.platform.web.ExpectedVersion;
import com.devcity.retailos.platform.web.RequestContext;
import com.devcity.retailos.tenancy.internal.model.ReceiptSettings;
import com.devcity.retailos.tenancy.internal.service.ReceiptSettingsService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Receipt settings, for screen A-84 (BIZ-03). Anyone signed in to the shop reads them, a register
 * too, since it prints with them; an owner ({@code tenant.settings} in every branch) changes them.
 */
@RestController
class ReceiptSettingsController {

  /** One line of 80 mm receipt paper. */
  static final int LINE = 42;

  private final ReceiptSettingsService settings;

  ReceiptSettingsController(ReceiptSettingsService settings) {
    this.settings = settings;
  }

  @GetMapping(path = "/api/v1/tenant/settings", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("isAuthenticated()")
  public ResponseEntity<ReceiptSettingsView> getSettings() {
    ReceiptSettings current = settings.settings();
    return ETags.ok(ReceiptSettingsView.of(current), current.version());
  }

  @PutMapping(
      path = "/api/v1/tenant/settings",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("hasPermission('*', 'tenant.settings')")
  public ResponseEntity<ReceiptSettingsView> changeSettings(
      @RequestHeader(HttpHeaders.IF_MATCH) ExpectedVersion expected,
      @Valid @RequestBody SettingsChange request) {
    ReceiptSettings changed =
        settings.change(
            RequestContext.current().map(RequestContext::userId).orElse(null),
            expected,
            new ReceiptSettings(
                request.headerLine1(),
                request.headerLine2(),
                request.phone(),
                request.returnPolicy(),
                request.footer(),
                request.printLogo(),
                request.printCashier(),
                request.printVatBreakdown(),
                request.printBarcode(),
                request.printQr(),
                request.languages(),
                Integer.parseInt(request.paperWidth()),
                request.taxInvoicePaper(),
                0));
    return ETags.ok(ReceiptSettingsView.of(changed), changed.version());
  }

  /**
   * What the receipt settings become: every setting, each text line at most 42 characters.
   *
   * @param headerLine1 empty prints the business name
   * @param headerLine2 empty prints the branch's address
   * @param languages EN, EN_SI, EN_TA or ALL
   * @param paperWidth 80 or 58 (mm)
   * @param taxInvoicePaper A4 or 80
   */
  record SettingsChange(
      @Size(max = LINE) String headerLine1,
      @Size(max = LINE) String headerLine2,
      @Size(max = LINE) String phone,
      @Size(max = LINE) String returnPolicy,
      @Size(max = LINE) String footer,
      @NotNull Boolean printLogo,
      @NotNull Boolean printCashier,
      @NotNull Boolean printVatBreakdown,
      @NotNull Boolean printBarcode,
      @NotNull Boolean printQr,
      @NotNull @Pattern(regexp = "EN|EN_SI|EN_TA|ALL") String languages,
      @NotNull @Pattern(regexp = "80|58") String paperWidth,
      @NotNull @Pattern(regexp = "A4|80") String taxInvoicePaper) {}

  /**
   * The receipt settings.
   *
   * @param headerLine1 absent: the business name prints
   * @param headerLine2 absent: the branch's address prints
   * @param languages EN, EN_SI, EN_TA or ALL
   * @param paperWidth 80 or 58 (mm)
   * @param taxInvoicePaper A4 or 80
   * @param version the ETag, sent back as If-Match to change them; 0 before the first save
   */
  record ReceiptSettingsView(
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
      String paperWidth,
      String taxInvoicePaper,
      long version) {

    static ReceiptSettingsView of(ReceiptSettings s) {
      return new ReceiptSettingsView(
          s.headerLine1(),
          s.headerLine2(),
          s.phone(),
          s.returnPolicy(),
          s.footer(),
          s.printLogo(),
          s.printCashier(),
          s.printVatBreakdown(),
          s.printBarcode(),
          s.printQr(),
          s.languages(),
          Integer.toString(s.paperWidth()),
          s.taxInvoicePaper(),
          s.version());
    }
  }
}
