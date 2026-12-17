package com.devcity.retailos.audit;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * One thing to write to the audit log (AUDT-01, dd:audit_log). Start with {@link #of} and add what
 * applies:
 *
 * <ul>
 *   <li>{@code before} and {@code after}: the entity's state, any value the application's JSON
 *       writes (a map or a record). Never a password, PIN, token, secret or card data: the log
 *       keeps them for years and reports read it.
 *   <li>{@code reason}: why, when the person gave one (a void, an adjustment, an override).
 *   <li>{@code approver}: the manager who approved it (AUTZ-06).
 *   <li>{@code actor} and {@code device}: the current request's signed-in person and register
 *       unless given, e.g. for what a register recorded offline.
 *   <li>{@code occurredAt}: now unless given, e.g. when the register did it.
 * </ul>
 *
 * @param action what happened, as {@code entity.verb} in lower case: {@code role.changed}, {@code
 *     user.deactivated}, {@code sign_in.failed}
 * @param entity the kind of thing it happened to, e.g. {@code role}
 * @param entityId which one; {@code null} when there is none
 */
public record AuditEntry(
    String action,
    String entity,
    UUID entityId,
    Object before,
    Object after,
    String reason,
    UUID approverId,
    UUID actorId,
    UUID deviceId,
    Instant occurredAt) {

  private static final Pattern ACTION = Pattern.compile("[a-z][a-z_]*(\\.[a-z][a-z_]*)+");
  private static final Pattern ENTITY = Pattern.compile("[a-z][a-z_]*");

  /** Reasons are what a person typed; longer ones are cut, never refused. */
  static final int MAX_REASON = 500;

  public AuditEntry {
    Objects.requireNonNull(action, "action");
    Objects.requireNonNull(entity, "entity");
    if (!ACTION.matcher(action).matches() || action.length() > 100) {
      throw new IllegalArgumentException("An action is entity.verb in lower case: " + action);
    }
    if (!ENTITY.matcher(entity).matches() || entity.length() > 50) {
      throw new IllegalArgumentException("An entity is a lower-case name: " + entity);
    }
    if (reason != null) {
      reason = reason.strip();
      if (reason.isEmpty()) {
        reason = null;
      } else if (reason.length() > MAX_REASON) {
        reason = reason.substring(0, MAX_REASON);
      }
    }
  }

  /** An entry for an action on one thing. */
  public static AuditEntry of(String action, String entity, UUID entityId) {
    return new AuditEntry(action, entity, entityId, null, null, null, null, null, null, null);
  }

  public AuditEntry before(Object state) {
    return new AuditEntry(
        action, entity, entityId, state, after, reason, approverId, actorId, deviceId, occurredAt);
  }

  public AuditEntry after(Object state) {
    return new AuditEntry(
        action, entity, entityId, before, state, reason, approverId, actorId, deviceId, occurredAt);
  }

  public AuditEntry reason(String why) {
    return new AuditEntry(
        action, entity, entityId, before, after, why, approverId, actorId, deviceId, occurredAt);
  }

  public AuditEntry approvedBy(UUID approver) {
    return new AuditEntry(
        action, entity, entityId, before, after, reason, approver, actorId, deviceId, occurredAt);
  }

  public AuditEntry by(UUID actor) {
    return new AuditEntry(
        action, entity, entityId, before, after, reason, approverId, actor, deviceId, occurredAt);
  }

  public AuditEntry from(UUID device) {
    return new AuditEntry(
        action, entity, entityId, before, after, reason, approverId, actorId, device, occurredAt);
  }

  public AuditEntry at(Instant when) {
    return new AuditEntry(
        action, entity, entityId, before, after, reason, approverId, actorId, deviceId, when);
  }
}
