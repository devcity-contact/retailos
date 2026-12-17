package com.devcity.retailos.iam.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.iam.IamError;
import com.devcity.retailos.iam.internal.model.TwoStepState;
import com.devcity.retailos.iam.internal.repository.TwoStepRepository;
import com.devcity.retailos.platform.error.DomainException;
import java.util.List;
import java.util.OptionalLong;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Two-step sign-in with an authenticator app (AUTN-08, ../Doc/security.html#authn).
 *
 * <ol>
 *   <li>{@link #startSetup}: a new secret, stored encrypted, and the {@code otpauth://} address for
 *       the app's QR code. Two-step sign-in stays off until it is confirmed.
 *   <li>{@link #confirm}: a code the app made from that secret turns it on, and gives ten recovery
 *       codes, shown once.
 *   <li>{@link #passesAtSignIn}: from then on sign-in needs a code from the app, or one recovery
 *       code; each code and each recovery code works once.
 * </ol>
 *
 * <p>Required for anyone whose role grants {@code tenant.settings} (the owner, and any admin role a
 * shop makes): sign-in gives them a setup-only token until they have set it up. Audit entries come
 * with AUDT-03.
 */
@Service
@Transactional
public class TwoStepService {

  private static final Logger log = LoggerFactory.getLogger(TwoStepService.class);

  /**
   * What an authenticator app needs to start making codes.
   *
   * @param otpauthUri the address to show as a QR code
   * @param secret the secret in base32, for typing in when the camera can't be used
   */
  public record Setup(String otpauthUri, String secret) {

    @Override
    public String toString() {
      return "Setup[***]";
    }
  }

  private final TwoStepRepository twoStep;
  private final TwoStepSecrets secrets;
  private final Totp totp;
  private final RecoveryCodes recoveryCodes;

  private final AuditApi audit;

  public TwoStepService(
      TwoStepRepository twoStep,
      TwoStepSecrets secrets,
      Totp totp,
      RecoveryCodes recoveryCodes,
      AuditApi audit) {
    this.twoStep = twoStep;
    this.secrets = secrets;
    this.totp = totp;
    this.recoveryCodes = recoveryCodes;
    this.audit = audit;
  }

  /**
   * Starts setting up two-step sign-in for the signed-in person. Starting again before confirming
   * replaces the secret.
   *
   * @throws DomainException {@code AUTH-006} if it is already on, {@code AUTH-001} for a person not
   *     of the current shop
   */
  public Setup startSetup(UUID userId) {
    TwoStepState state = person(userId);
    if (state.enabled()) {
      throw new DomainException(IamError.TWO_STEP_ALREADY_ON);
    }
    byte[] secret = totp.newSecret();
    if (!twoStep.startSetup(userId, secrets.encrypt(userId, secret))) {
      throw new DomainException(IamError.TWO_STEP_ALREADY_ON);
    }
    String account = state.email() == null ? userId.toString() : state.email();
    return new Setup(totp.uri(account, secret), Totp.base32(secret));
  }

  /**
   * Turns two-step sign-in on with a code from the app.
   *
   * @return the ten recovery codes, to show once
   * @throws DomainException {@code AUTH-005} for a wrong code or no setup started, {@code AUTH-006}
   *     if it is already on
   */
  public List<String> confirm(UUID userId, String code) {
    TwoStepState state = person(userId);
    if (state.enabled()) {
      throw new DomainException(IamError.TWO_STEP_ALREADY_ON);
    }
    if (state.encryptedSecret() == null) {
      throw new DomainException(IamError.WRONG_TWO_STEP_CODE);
    }
    OptionalLong step = totp.accepts(secrets.decrypt(userId, state.encryptedSecret()), code, null);
    if (step.isEmpty()) {
      throw new DomainException(IamError.WRONG_TWO_STEP_CODE);
    }
    List<String> codes = recoveryCodes.generate();
    if (!twoStep.turnOn(
        userId, step.getAsLong(), codes.stream().map(recoveryCodes::hash).toList())) {
      throw new DomainException(IamError.TWO_STEP_ALREADY_ON);
    }
    log.info("Two-step sign-in turned on for user {}", userId);
    audit.record(AuditEntry.of("two_step.turned_on", "app_user", userId));
    return codes;
  }

  /**
   * Whether the code from the app, or else the recovery code, lets this person in; a code that
   * passes is used up. Runs in the sign-in's transaction, as the person's shop.
   */
  public boolean passesAtSignIn(UUID userId, String code, String recoveryCode) {
    TwoStepState state = twoStep.state(userId).orElse(null);
    if (state == null || !state.enabled() || state.encryptedSecret() == null) {
      return false;
    }
    if (code != null && !code.isBlank()) {
      OptionalLong step =
          totp.accepts(secrets.decrypt(userId, state.encryptedSecret()), code, state.lastStep());
      return step.isPresent() && twoStep.useStep(userId, step.getAsLong());
    }
    if (recoveryCode != null && !recoveryCode.isBlank()) {
      boolean used = twoStep.useRecoveryCode(userId, recoveryCodes.hash(recoveryCode));
      if (used) {
        log.info("Recovery code used by user {}", userId);
        audit.record(AuditEntry.of("two_step.recovery_code_used", "app_user", userId).by(userId));
      }
      return used;
    }
    return false;
  }

  /** Whether this person has two-step sign-in on. */
  @Transactional(readOnly = true)
  public boolean enabled(UUID userId) {
    return twoStep.state(userId).map(TwoStepState::enabled).orElse(false);
  }

  /** Whether this person must use two-step sign-in: a role of theirs grants tenant.settings. */
  @Transactional(readOnly = true)
  public boolean required(UUID userId) {
    return twoStep.requiresTwoStep(userId);
  }

  private TwoStepState person(UUID userId) {
    return twoStep.state(userId).orElseThrow(() -> new DomainException(IamError.SIGN_IN_REQUIRED));
  }
}
