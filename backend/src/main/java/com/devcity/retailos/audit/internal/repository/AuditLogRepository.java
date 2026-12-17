package com.devcity.retailos.audit.internal.repository;

import com.devcity.retailos.audit.internal.model.AuditFilter;
import com.devcity.retailos.audit.internal.model.AuditRecord;
import com.devcity.retailos.platform.paging.PageQuery;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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

  /** One page of the current shop's entries that match. */
  public List<AuditRecord> page(AuditFilter filter, PageQuery<AuditRecord> page) {
    StringBuilder sql =
        new StringBuilder(
            """
            select l.seq, l.created_at, l.occurred_at, l.actor_id, l.approver_id, l.device_id, l.action,
                   l.entity, l.entity_id, l.before::text as before, l.after::text as after, l.reason
              from audit_log l
             where l.tenant_id = %s
            """
                .formatted(CURRENT_SHOP));
    Map<String, Object> params = new HashMap<>();
    if (filter.entity() != null) {
      sql.append(" and l.entity = :entity");
      params.put("entity", filter.entity());
    }
    if (filter.entityId() != null) {
      sql.append(" and l.entity_id = :entityId");
      params.put("entityId", filter.entityId());
    }
    if (filter.actorId() != null) {
      sql.append(" and l.actor_id = :actorId");
      params.put("actorId", filter.actorId());
    }
    if (filter.action() != null) {
      sql.append(" and l.action = :action");
      params.put("action", filter.action());
    }
    if (filter.from() != null) {
      sql.append(" and l.occurred_at >= :from");
      params.put("from", OffsetDateTime.ofInstant(filter.from(), ZoneOffset.UTC));
    }
    if (filter.to() != null) {
      sql.append(" and l.occurred_at < :to");
      params.put("to", OffsetDateTime.ofInstant(filter.to(), ZoneOffset.UTC));
    }
    sql.append(" and ")
        .append(page.afterCondition())
        .append(" order by ")
        .append(page.orderBy())
        .append(" limit :limit");
    return jdbc.sql(sql.toString())
        .params(params)
        .params(page.afterParams())
        .param("limit", page.fetchSize())
        .query((rs, n) ->
            new AuditRecord(
                rs.getLong("seq"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                rs.getObject("occurred_at", OffsetDateTime.class).toInstant(),
                rs.getObject("actor_id", UUID.class),
                rs.getObject("approver_id", UUID.class),
                rs.getObject("device_id", UUID.class),
                rs.getString("action"),
                rs.getString("entity"),
                rs.getObject("entity_id", UUID.class),
                rs.getString("before"),
                rs.getString("after"),
                rs.getString("reason")))
        .list();
  }

  /**
   * Where the current shop's chain is broken (AUDT-05): the {@code seq} of each entry whose stored
   * hash isn't the hash of its own fields (it was changed), or whose {@code prev_hash} isn't the
   * previous entry's hash (one before it was removed or changed), oldest first, at most {@code
   * limit}. Empty for a whole chain. Removing the newest entries leaves no break to find here.
   */
  public List<Long> chainBreaks(int limit) {
    return jdbc.sql(
            """
            select seq from (
              select seq,
                     hash = audit_entry_hash(prev_hash, tenant_id, seq, occurred_at, actor_id,
                                             approver_id, device_id, action, entity, entity_id,
                                             before, after, reason) as hash_holds,
                     prev_hash is not distinct from lag(hash) over (order by seq) as link_holds
                from audit_log
               where tenant_id = %s
            ) checked
             where not hash_holds or not link_holds
             order by seq
             limit :limit
            """
                .formatted(CURRENT_SHOP))
        .param("limit", limit)
        .query(Long.class)
        .list();
  }
}
