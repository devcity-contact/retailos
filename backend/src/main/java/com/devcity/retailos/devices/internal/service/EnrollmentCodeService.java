package com.devcity.retailos.devices.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.devices.internal.repository.EnrollmentRepository;
import com.devcity.retailos.platform.error.CommonError;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.time.BusinessCalendar;
import com.devcity.retailos.platform.web.RequestContext;
import com.devcity.retailos.tenancy.TenancyApi;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Making a one-time enrollment code for a register (DEVC-02, ../Doc/offline-sync.html#bootstrap,
 * screen A-83): the manager reads it to whoever sets the new till up, which enrolls with it
 * (DEVC-03). It works once, for 15 minutes; a newer code for the register ends any unused one. The
 * code is returned once and never kept, logged or audited, only its hash stored.
 */
@Service
public class EnrollmentCodeService {

  static final Duration LIFETIME = Duration.ofMinutes(15);

  private final EnrollmentRepository enrollments;
  private final TenancyApi tenancy;
  private final BusinessCalendar calendar;
  private final AuditApi audit;

  public EnrollmentCodeService(
      EnrollmentRepository enrollments,
      TenancyApi tenancy,
      BusinessCalendar calendar,
      AuditApi audit) {
    this.enrollments = enrollments;
    this.tenancy = tenancy;
    this.calendar = calendar;
    this.audit = audit;
  }

  /** A new code and when it stops working. */
  public record NewCode(UUID registerId, String code, Instant expiresAt) {

    @Override
    public String toString() {
      return "NewCode[registerId=" + registerId + ", code=***, expiresAt=" + expiresAt + "]";
    }
  }

  /**
   * The branch of an active register of the shop, so the code can be checked against it.
   *
   * @throws DomainException {@code 404 REQ-001} for a register the shop doesn't have, or a
   *     deactivated one
   */
  @Transactional(readOnly = true)
  public UUID branchOf(UUID registerId) {
    return tenancy
        .activeRegisterBranch(registerId)
        .orElseThrow(() -> new DomainException(CommonError.NOT_FOUND));
  }

  /** Makes a code for the register, which is in that branch. */
  @Transactional
  @PreAuthorize("hasPermission(#branchId, 'device.manage')")
  public NewCode create(UUID branchId, UUID registerId) {
    if (!tenancy.activeRegisterBranch(registerId).map(branchId::equals).orElse(false)) {
      throw new DomainException(CommonError.NOT_FOUND);
    }
    Instant now = calendar.now();
    enrollments.expireUnused(registerId, now);
    String code = EnrollmentCodes.newCode();
    Instant expiresAt = now.plus(LIFETIME);
    UUID by = RequestContext.current().map(RequestContext::userId).orElse(null);
    enrollments.add(registerId, EnrollmentCodes.hash(code), expiresAt, by);
    audit.record(AuditEntry.of("enrollment_code.created", "register", registerId));
    return new NewCode(registerId, code, expiresAt);
  }
}
