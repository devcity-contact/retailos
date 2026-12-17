package com.devcity.retailos.devices.internal.service;

import com.devcity.retailos.devices.DevicesError;
import com.devcity.retailos.devices.internal.repository.DeviceRepository;
import com.devcity.retailos.iam.DeviceToken;
import com.devcity.retailos.iam.IamApi;
import com.devcity.retailos.iam.IamError;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.time.BusinessCalendar;
import com.devcity.retailos.platform.web.RequestContext;
import com.devcity.retailos.tenancy.TenancyApi;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A register's own access token, for a request it signed with its private key (DEVC-04,
 * ../Doc/security.html#authn). The assertion names its shop; the device, its key and its register
 * are looked up there, under row-level security, and the signature decides. A locked or retired
 * device, or one whose register was deactivated, gets {@code 403 DEV-002}; anything else that
 * doesn't hold, {@code 401 AUTH-001} without saying why.
 */
@Service
public class DeviceTokenService {

  private static final Logger log = LoggerFactory.getLogger(DeviceTokenService.class);

  private final DeviceRepository devices;
  private final DeviceAssertions assertions;
  private final TenancyApi tenancy;
  private final IamApi iam;
  private final BusinessCalendar calendar;
  private final TransactionTemplate transactions;

  public DeviceTokenService(
      DeviceRepository devices,
      DeviceAssertions assertions,
      TenancyApi tenancy,
      IamApi iam,
      BusinessCalendar calendar,
      PlatformTransactionManager transactionManager) {
    this.devices = devices;
    this.assertions = assertions;
    this.tenancy = tenancy;
    this.iam = iam;
    this.calendar = calendar;
    this.transactions = new TransactionTemplate(transactionManager);
  }

  /** A register's own access token and when it stops working. */
  public record Issued(String value, Instant expiresAt) {

    @Override
    public String toString() {
      return "Issued[***, expiresAt=" + expiresAt + "]";
    }
  }

  /**
   * A token for the device, if the assertion is its own.
   *
   * @throws DomainException {@code 401 AUTH-001}, {@code 403 DEV-002}
   */
  public Issued token(UUID deviceId, String assertion) {
    UUID tenantId = assertions.claimedShop(assertion).orElseThrow(DeviceTokenService::refused);
    RequestContext context =
        RequestContext.current()
            .orElseGet(() -> RequestContext.forBackgroundWork(tenantId))
            .signedIn(tenantId, null, null);
    return context.call(
        () -> transactions.execute(status -> tokenIn(tenantId, deviceId, assertion)));
  }

  private Issued tokenIn(UUID tenantId, UUID deviceId, String assertion) {
    Instant now = calendar.now();
    DeviceRepository.Credential device =
        devices.credential(deviceId).orElseThrow(DeviceTokenService::refused);
    if (!assertions.accepts(assertion, deviceId, tenantId, device.publicKey(), now)) {
      throw refused();
    }
    UUID branchId = tenancy.activeRegisterBranch(device.registerId()).orElse(null);
    if (!"ACTIVE".equals(device.status()) || branchId == null) {
      log.info("Device token refused: device {} is {}", deviceId, device.status());
      throw new DomainException(DevicesError.DEVICE_NOT_ACTIVE);
    }
    devices.seen(deviceId, now);
    DeviceToken token = iam.deviceToken(tenantId, branchId, deviceId);
    return new Issued(token.value(), token.expiresAt());
  }

  private static DomainException refused() {
    log.info("Device token refused: the assertion doesn't hold");
    return new DomainException(IamError.SIGN_IN_REQUIRED);
  }
}
