package com.devcity.retailos.audit.internal.model;

import java.time.Instant;
import java.util.UUID;

/**
 * What a search of the audit log asks for (AUDT-04); each part is optional.
 *
 * @param from entries that occurred at or after it
 * @param to entries that occurred before it
 */
public record AuditFilter(
    String entity, UUID entityId, UUID actorId, String action, Instant from, Instant to) {}
