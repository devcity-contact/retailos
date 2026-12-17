package com.devcity.retailos.audit.internal.repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The audit log (AUDT-01, dd:audit_log): append-only for the application, which may only insert and
 * read (INV-09). The database chains each new entry to the shop's last one (V12's trigger).
 */
@Repository
public class AuditLogRepository {

  /** The shop the transaction is set to; null, matching nothing, without one. */
  private static final String CURRENT_SHOP =
      "nullif(current_setting('app.tenant_id', true), '')::uuid";

  private final JdbcClient jdbc;

  public AuditLogRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** An entry as it is written; JSON already as text. */
  public record NewEntry(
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

  /**
   * Adds the entry to the current shop's chain, holding the shop's chain lock until the transaction
   * ends: its {@code seq} is drawn inside the lock, so the shop's seq order is its chain order.
   *
   * @return its seq
   */
  public long append(NewEntry entry) {
    jdbc.sql(
            "select pg_advisory_xact_lock(hashtextextended('audit_log:' || %s::text, 0))"
                .formatted(CURRENT_SHOP))
        .query()
        .listOfRows();
    return jdbc.sql(
            """
            insert into audit_log (tenant_id, occurred_at, actor_id, approver_id, device_id,
                                   action, entity, entity_id, before, after, reason, created_by)
            values (%s, :occurred, :actor, :approver, :device, :action, :entity, :entityId,
                    cast(:before as jsonb), cast(:after as jsonb), :reason, :actor)
            returning seq
            """
                .formatted(CURRENT_SHOP))
        .param("occurred", OffsetDateTime.ofInstant(entry.occurredAt(), ZoneOffset.UTC))
        .param("actor", entry.actorId())
        .param("approver", entry.approverId())
        .param("device", entry.deviceId())
        .param("action", entry.action())
        .param("entity", entry.entity())
        .param("entityId", entry.entityId())
        .param("before", entry.before())
        .param("after", entry.after())
        .param("reason", entry.reason())
        .query(Long.class)
        .single();
  }

  /** How many entries the current shop's log has. */
  public long count() {
    return jdbc.sql("select count(*) from audit_log where tenant_id = " + CURRENT_SHOP)
        .query(Long.class)
        .single();
  }
}
