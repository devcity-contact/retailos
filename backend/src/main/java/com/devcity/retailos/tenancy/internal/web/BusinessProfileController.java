package com.devcity.retailos.tenancy.internal.web;

import com.devcity.retailos.platform.web.ETags;
import com.devcity.retailos.platform.web.ExpectedVersion;
import com.devcity.retailos.platform.web.RequestContext;
import com.devcity.retailos.tenancy.internal.model.BusinessProfile;
import com.devcity.retailos.tenancy.internal.service.BusinessProfileService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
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
 * The business profile, for screen A-80 (BIZ-02). Anyone signed in to the shop reads it, a register
 * too, since receipts print the name, address and VAT number; an owner ({@code tenant.settings} in
 * every branch) changes it.
 */
@RestController
class BusinessProfileController {

  /** A Sri Lankan VAT number: the nine-digit TIN, a dash and four digits, e.g. 114128890-7000. */
  static final String VAT_NUMBER = "([0-9]{9}-[0-9]{4})?";

  private final BusinessProfileService profiles;

  BusinessProfileController(BusinessProfileService profiles) {
    this.profiles = profiles;
  }

  @GetMapping(path = "/api/v1/tenant", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("isAuthenticated()")
  public ResponseEntity<BusinessProfileView> getProfile() {
    BusinessProfile profile = profiles.profile();
    return ETags.ok(
        BusinessProfileView.of(profile, profiles.enabledModules(), profiles.logoUrl().orElse(null)),
        profile.version());
  }

  @PutMapping(
      path = "/api/v1/tenant",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("hasPermission('*', 'tenant.settings')")
  public ResponseEntity<BusinessProfileView> changeProfile(
      @RequestHeader(HttpHeaders.IF_MATCH) ExpectedVersion expected,
      @Valid @RequestBody ProfileChange request) {
    BusinessProfile changed =
        profiles.change(
            RequestContext.current().map(RequestContext::userId).orElse(null),
            expected,
            request.name(),
            request.address(),
            request.phone(),
            request.vatNumber());
    return ETags.ok(
        BusinessProfileView.of(changed, profiles.enabledModules(), profiles.logoUrl().orElse(null)),
        changed.version());
  }

  /**
   * What the business profile becomes.
   *
   * @param name the legal business name, as on tax documents
   * @param address the registered address; empty for none
   * @param phone empty for none
   * @param vatNumber nine digits, a dash and four digits, e.g. 114128890-7000; empty for a shop not
   *     registered for VAT
   */
  record ProfileChange(
      @NotBlank @Size(max = 200) String name,
      @Size(max = 300) String address,
      @Size(max = 30) String phone,
      @Pattern(regexp = VAT_NUMBER) String vatNumber) {}

  /**
   * The business profile.
   *
   * @param vatNumber absent for a shop not registered for VAT
   * @param timeZone where business dates are worked out; not changed here
   * @param status TRIAL, ACTIVE, GRACE, LOCKED or SUSPENDED
   * @param plan LITE, STARTER, BUSINESS or ENTERPRISE
   * @param enabledModules the optional modules switched on, e.g. PHARMACY
   * @param logoUrl where to fetch the logo (BIZ-03); absent without one
   * @param version the ETag, sent back as If-Match to change it
   */
  record BusinessProfileView(
      UUID id,
      String name,
      String address,
      String phone,
      String vatNumber,
      String timeZone,
      String status,
      String plan,
      List<String> enabledModules,
      String logoUrl,
      long version) {

    static BusinessProfileView of(
        BusinessProfile profile, List<String> enabledModules, String logoUrl) {
      return new BusinessProfileView(
          profile.id(),
          profile.name(),
          profile.address(),
          profile.phone(),
          profile.vatNumber(),
          profile.timeZone(),
          profile.status(),
          profile.plan(),
          enabledModules,
          logoUrl,
          profile.version());
    }
  }
}
