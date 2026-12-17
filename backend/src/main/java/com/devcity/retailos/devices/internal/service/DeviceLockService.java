package com.devcity.retailos.devices.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.devices.DevicesError;
import com.devcity.retailos.devices.internal.repository.DeviceRepository;
import com.devcity.retailos.devices.internal.repository.DeviceRepository.Credential;
import com.devcity.retailos.platform.error.CommonError;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.tenancy.TenancyApi;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Locking and unlocking a register's device (DEVC-06, screen A-83). A lock takes effect at once:
 * every request of the device, its own token's and those of anyone signed in on it, is checked
 * against its status (DeviceStatusInterceptor), so they get {@code 403 DEV-002} from the next one.
 * Both are audited with the reason.
 */
@Service
public class DeviceLockService {

  private static final Logger log = LoggerFactory.getLogger(DeviceLockService.class);

  private static final String ACTIVE = "ACTIVE";
  private static final String LOCKED = "LOCKED";
  private static final String RETIRED = "RETIRED";

  private final DeviceRepository devices;
  private final TenancyApi tenancy;
  private final AuditApi audit;

  public DeviceLockService(DeviceRepository devices, TenancyApi tenancy, AuditApi audit) {
    this.devices = devices;
    this.tenancy = tenancy;
    this.audit = audit;
  }

  /**
   * The branch of the device's register, so the change can be checked against it.
   *
   * @throws DomainException {@code 404 REQ-001} for a device the shop doesn't have, or one of a
   *     deactivated register
   */
  @Transactional(readOnly = true)
  public UUID branchOf(UUID deviceId) {
    return devices
        .credential(deviceId)
        .flatMap(device -> tenancy.activeRegisterBranch(device.registerId()))
        .orElseThrow(() -> new DomainException(CommonError.NOT_FOUND));
  }

  /** Locks the device, which is in that branch. A locked or retired one stays as it is. */
  @Transactional
  @PreAuthorize("hasPermission(#branchId, 'device.manage')")
  public void lock(UUID branchId, UUID deviceId, String reason) {
    Credential device = deviceIn(branchId, deviceId);
    if (ACTIVE.equals(device.status()) && devices.changeStatus(deviceId, ACTIVE, LOCKED)) {
      audit.record(
          AuditEntry.of("device.locked", "device", deviceId)
              .before(Map.of("status", ACTIVE))
              .after(Map.of("status", LOCKED))
              .reason(reason));
      log.info("Device {} locked", deviceId);
    }
  }

  /**
   * Unlocks the device, which is in that branch. An active one stays as it is.
   *
   * @throws DomainException {@code 409 DEV-003} for a retired device: the register is enrolled
   *     again instead
   */
  @Transactional
  @PreAuthorize("hasPermission(#branchId, 'device.manage')")
  public void unlock(UUID branchId, UUID deviceId, String reason) {
    Credential device = deviceIn(branchId, deviceId);
    if (RETIRED.equals(device.status())) {
      throw new DomainException(DevicesError.DEVICE_RETIRED);
    }
    if (LOCKED.equals(device.status()) && devices.changeStatus(deviceId, LOCKED, ACTIVE)) {
      audit.record(
          AuditEntry.of("device.unlocked", "device", deviceId)
              .before(Map.of("status", LOCKED))
              .after(Map.of("status", ACTIVE))
              .reason(reason));
      log.info("Device {} unlocked", deviceId);
    }
  }

  /** The device, if its register is still in that branch. */
  private Credential deviceIn(UUID branchId, UUID deviceId) {
    return devices
        .credential(deviceId)
        .filter(device ->
            tenancy.activeRegisterBranch(device.registerId()).map(branchId::equals).orElse(false))
        .orElseThrow(() -> new DomainException(CommonError.NOT_FOUND));
  }
}
