package com.devcity.retailos.audit.internal.model;

import java.time.Instant;
import java.util.UUID;

/**
 * One entry of the audit log as it is read back (AUDT-04, dd:audit_log).
 *
 * @param seq its place in the shop's chain
 * @param recordedAt when the server added it
 * @param occurredAt when it happened: earlier than recordedAt for what a register did offline
 * @param before the JSON text stored, or {@code null}
 * @param after the JSON text stored, or {@code null}
 */
public record AuditRecord(
    long seq,
    Instant recordedAt,
    Instant occurredAt,
    UUID actorId,
    UUID approverId,
    UUID deviceId,
    String action,
    String entity,
    UUID entityId,
    String before,
    String after,
    String reason) {}
