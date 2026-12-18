package com.devcity.retailos.devices.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.devices.DevicesError;
import com.devcity.retailos.devices.internal.repository.DeviceRepository;
import com.devcity.retailos.devices.internal.repository.EnrollmentRepository;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.error.InvalidField;
import com.devcity.retailos.platform.error.InvalidRequestException;
import com.devcity.retailos.platform.time.BusinessCalendar;
import com.devcity.retailos.platform.web.RequestContext;
import com.devcity.retailos.tenancy.PlanFeature;
import com.devcity.retailos.tenancy.RegisterSummary;
import com.devcity.retailos.tenancy.TenancyApi;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Enrolling a register with a one-time code (DEVC-03, ../Doc/offline-sync.html#bootstrap). The
 * device's key pair is its credential: the server keeps only the public key, and the device signs
 * for its tokens with the private one, which never leaves it (DEVC-04).
 *
 * <p>The code is found by its hash before the shop is known ({@code enrollment_by_code}); the rest
 * runs as that shop: the code is used up, once however many try; the register's earlier device, if
 * any, is retired; the new one is added and audited. An unknown, used or expired code, or a
 * register deactivated since, is {@code 400 DEV-001}, without saying which.
 */
@Service
public class EnrollService {

  private static final Logger log = LoggerFactory.getLogger(EnrollService.class);

  private final EnrollmentRepository enrollments;
  private final DeviceRepository devices;
  private final TenancyApi tenancy;
  private final BusinessCalendar calendar;
  private final AuditApi audit;
  private final TransactionTemplate transactions;

  public EnrollService(
      EnrollmentRepository enrollments,
      DeviceRepository devices,
      TenancyApi tenancy,
      BusinessCalendar calendar,
      AuditApi audit,
      PlatformTransactionManager transactionManager) {
    this.enrollments = enrollments;
    this.devices = devices;
    this.tenancy = tenancy;
    this.calendar = calendar;
    this.audit = audit;
    this.transactions = new TransactionTemplate(transactionManager);
  }

  /** What a newly enrolled device needs to start. */
  public record Enrolled(
      UUID deviceId,
      UUID tenantId,
      UUID registerId,
      String registerCode,
      UUID branchId,
      String branchCode,
      long nextReceiptSeq) {}

  /**
   * Enrolls the device on the code's register.
   *
   * @param platform WINDOWS or ANDROID
   * @throws InvalidRequestException {@code INVALID} on {@code publicKey} for anything but an EC
   *     P-256 public key
   * @throws DomainException {@code 400 DEV-001} for a code that doesn't work; {@code 403 PLAN-001}
   *     for a Windows register on a plan without them (Lite)
   */
  public Enrolled enroll(String code, String publicKey, String platform, String appVersion) {
    String key = DevicePublicKeys.normalized(publicKey);
    if (key == null) {
      throw new InvalidRequestException("publicKey", InvalidField.INVALID);
    }
    String normalized = EnrollmentCodes.normalized(code);
    EnrollmentRepository.Found found =
        normalized == null
            ? null
            : transactions
                .execute(status -> enrollments.byCode(EnrollmentCodes.hash(normalized)))
                .orElse(null);
    if (found == null) {
      log.info("Enrollment refused: no working code");
      throw new DomainException(DevicesError.ENROLLMENT_CODE_INVALID);
    }
    RequestContext context =
        RequestContext.current()
            .orElseGet(() -> RequestContext.forBackgroundWork(found.tenantId()))
            .signedIn(found.tenantId(), null, null);
    Enrolled enrolled =
        context.call(() ->
            transactions.execute(status -> enrollIn(found, key, platform, blankless(appVersion))));
    if (enrolled == null) {
      log.info("Enrollment refused: the code was used meanwhile, or its register deactivated");
      throw new DomainException(DevicesError.ENROLLMENT_CODE_INVALID);
    }
    log.info(
        "Device {} enrolled on register {} of tenant {}",
        enrolled.deviceId(),
        enrolled.registerId(),
        enrolled.tenantId());
    return enrolled;
  }

  /** In the code's shop: uses it, retires the earlier device, adds the new one; null if refused. */
  private Enrolled enrollIn(
      EnrollmentRepository.Found found, String key, String platform, String appVersion) {
    Instant now = calendar.now();
    RegisterSummary register = tenancy.activeRegister(found.registerId()).orElse(null);
    if (register == null) {
      return null;
    }
    if ("WINDOWS".equals(platform)) {
      // Refused before the code is used: it still enrolls an Android register (BIZ-06).
      tenancy.requireFeature(PlanFeature.WINDOWS_REGISTER);
    }
    if (!enrollments.use(found.id(), now)) {
      return null;
    }
    int retired = devices.retireCurrent(register.id());
    UUID deviceId = devices.add(register.id(), platform, appVersion, key);
    audit.record(
        AuditEntry.of("device.enrolled", "device", deviceId)
            .from(deviceId)
            .after(
                Map.of(
                    "registerId",
                    register.id(),
                    "platform",
                    platform,
                    "appVersion",
                    appVersion == null ? "" : appVersion,
                    "replacedDevices",
                    retired)));
    return new Enrolled(
        deviceId,
        found.tenantId(),
        register.id(),
        register.code(),
        register.branchId(),
        register.branchCode(),
        register.lastReceiptSeq() + 1);
  }

  private static String blankless(String text) {
    return text == null || text.isBlank() ? null : text.strip();
  }
}
