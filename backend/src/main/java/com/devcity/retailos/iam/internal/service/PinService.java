package com.devcity.retailos.iam.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.iam.IamError;
import com.devcity.retailos.iam.internal.repository.PinRepository;
import com.devcity.retailos.platform.error.CommonError;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.error.InvalidField;
import com.devcity.retailos.platform.error.InvalidRequestException;
import com.devcity.retailos.platform.error.TooManyRequestsException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Staff PINs for signing in on a register (AUTN-16, ../Doc/security.html#authn): 4 to 6 digits that
 * pass {@link PinPolicy}, stored as an Argon2id hash with its own salt, the same format the
 * register checks offline once the hash reaches it by sync.
 *
 * <p>The core of the task. Its two endpoints call it when what they need exists: setting a PIN,
 * {@code PUT /api/v1/users/{id}/pin} with {@code user.manage}, comes with the users API (AUTZ-07);
 * signing in with one, {@code POST /api/v1/auth/pin} on an enrolled register, with device tokens
 * (DEVC-04). Both run as the current shop. Audit entries come with AUDT-03.
 */
@Service
@Transactional
public class PinService {

  private static final Logger log = LoggerFactory.getLogger(PinService.class);

  private final PinRepository pins;
  private final PinPolicy policy;
  private final PasswordHasher hasher;
  private final PinLockouts lockouts;

  private final AuditApi audit;

  public PinService(
      PinRepository pins,
      PinPolicy policy,
      PasswordHasher hasher,
      PinLockouts lockouts,
      AuditApi audit) {
    this.pins = pins;
    this.policy = policy;
    this.hasher = hasher;
    this.lockouts = lockouts;
    this.audit = audit;
  }

  /**
   * Sets or resets the person's PIN.
   *
   * @throws InvalidRequestException {@code VAL-001} for a PIN the policy refuses, on {@code pin}
   * @throws DomainException {@code REQ-001} for someone not of the shop, or turned off
   */
  public void setPin(UUID userId, String pin) {
    List<InvalidField> problems = policy.check("pin", pin);
    if (!problems.isEmpty()) {
      throw new InvalidRequestException(problems);
    }
    if (!pins.replacePinHash(userId, hasher.hash(pin))) {
      throw new DomainException(CommonError.NOT_FOUND);
    }
    log.info("PIN set for user {}", userId);
    audit.record(AuditEntry.of("pin.set", "app_user", userId));
  }

  /**
   * Checks the person's PIN on a register. After five wrong ones in a row the register is locked
   * for five minutes, for everyone.
   *
   * @throws TooManyRequestsException the register is locked: {@code 429} with {@code Retry-After}
   * @throws DomainException {@code AUTH-010} for a wrong PIN, or someone without one
   */
  public void checkPin(UUID deviceId, UUID userId, String pin) {
    Duration locked = lockouts.lockedFor(deviceId);
    if (!locked.isZero()) {
      throw new TooManyRequestsException((locked.toMillis() + 999) / 1000);
    }
    String stored = pins.pinHash(userId).orElse(null);
    PasswordHasher.Check check =
        stored == null ? PasswordHasher.Check.NO_MATCH : hasher.check(pin, stored);
    if (stored == null) {
      hasher.checkWithoutUser(pin == null ? "" : pin);
    }
    if (!check.matches()) {
      boolean nowLocked = lockouts.failed(deviceId);
      log.info("Wrong PIN for user {} on device {}", userId, deviceId);
      // The refusal rolls this transaction back: the entries are written after it (AUDT-03).
      audit.recordRegardless(
          AuditEntry.of("pin.failed", "app_user", userId).by(userId).from(deviceId));
      if (nowLocked) {
        audit.recordRegardless(
            AuditEntry.of("pin.locked_out", "device", deviceId).by(userId).from(deviceId));
      }
      throw new DomainException(IamError.WRONG_PIN);
    }
    lockouts.succeeded(deviceId);
    if (check.needsRehash()) {
      pins.replacePinHash(userId, hasher.hash(pin));
    }
  }
}
