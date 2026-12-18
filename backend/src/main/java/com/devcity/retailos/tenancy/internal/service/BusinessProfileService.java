package com.devcity.retailos.tenancy.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.platform.error.CommonError;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.web.ExpectedVersion;
import com.devcity.retailos.tenancy.internal.model.BusinessProfile;
import com.devcity.retailos.tenancy.internal.model.StoredLogo;
import com.devcity.retailos.tenancy.internal.repository.LogoRepository;
import com.devcity.retailos.tenancy.internal.repository.TenantRepository;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The shop's business details, for screen A-80 (BIZ-02): name, address, phone and VAT number, as
 * printed on tax documents. Status, plan and time zone are shown, not changed here.
 */
@Service
public class BusinessProfileService {

  private final TenantRepository tenants;
  private final LogoRepository logos;
  private final AuditApi audit;

  public BusinessProfileService(TenantRepository tenants, LogoRepository logos, AuditApi audit) {
    this.tenants = tenants;
    this.logos = logos;
    this.audit = audit;
  }

  /**
   * The current shop's details.
   *
   * @throws DomainException {@code 404 REQ-001} without a shop
   */
  @Transactional(readOnly = true)
  public BusinessProfile profile() {
    return tenants.profile().orElseThrow(() -> new DomainException(CommonError.NOT_FOUND));
  }

  /** Where to fetch the current shop's logo (BIZ-03); empty if it has none. */
  @Transactional(readOnly = true)
  public Optional<String> logoUrl() {
    return logos.details().map(StoredLogo::url);
  }

  /** The optional modules the current shop has switched on, e.g. {@code [PHARMACY]}, by key. */
  @Transactional(readOnly = true)
  public List<String> enabledModules() {
    return tenants.enabledModules().stream().sorted().toList();
  }

  /**
   * Changes the current shop's details, audited with what they were and became.
   *
   * @param vatNumber {@code null} or blank for a shop not registered for VAT
   * @throws DomainException {@code 412 REQ-006} if someone changed them since {@code expected}
   */
  @Transactional
  public BusinessProfile change(
      UUID by,
      ExpectedVersion expected,
      String name,
      String address,
      String phone,
      String vatNumber) {
    BusinessProfile before = profile();
    expected.check(before.version());
    if (!tenants.changeProfile(
        expected.version(),
        name.strip(),
        blankless(address),
        blankless(phone),
        blankless(vatNumber),
        by)) {
      throw new DomainException(CommonError.CHANGED);
    }
    BusinessProfile after = profile();
    audit.record(
        AuditEntry.of("tenant.changed", "tenant", after.id())
            .before(state(before))
            .after(state(after)));
    return after;
  }

  private static Map<String, Object> state(BusinessProfile profile) {
    Map<String, Object> state = new LinkedHashMap<>();
    state.put("name", profile.name());
    state.put("address", profile.address() == null ? "" : profile.address());
    state.put("phone", profile.phone() == null ? "" : profile.phone());
    state.put("vatNumber", profile.vatNumber() == null ? "" : profile.vatNumber());
    return state;
  }

  private static String blankless(String text) {
    return text == null || text.isBlank() ? null : text.strip();
  }
}
