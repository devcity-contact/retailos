package com.devcity.retailos.audit.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.audit.internal.repository.AuditLogRepository;
import com.devcity.retailos.platform.time.BusinessCalendar;
import com.devcity.retailos.platform.web.RequestContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes audit entries (AUDT-01) into the current shop's hash chain (AUDT-02), in the caller's
 * transaction. The shop, and by default the actor and device, come from the {@link RequestContext};
 * {@code before} and {@code after} are written as JSON by the application's own mapper.
 */
@Service
public class AuditWriter implements AuditApi {

  private final AuditLogRepository log;
  private final JsonMapper json;
  private final BusinessCalendar calendar;

  public AuditWriter(AuditLogRepository log, JsonMapper json, BusinessCalendar calendar) {
    this.log = log;
    this.json = json;
    this.calendar = calendar;
  }

  @Override
  @Transactional
  public void record(AuditEntry entry) {
    RequestContext context =
        RequestContext.current()
            .filter(current -> current.tenantId() != null)
            .orElseThrow(() -> new IllegalStateException("An audit entry needs a shop"));
    log.append(
        new AuditLogRepository.NewEntry(
            entry.occurredAt() == null ? calendar.now() : entry.occurredAt(),
            entry.actorId() == null ? context.userId() : entry.actorId(),
            entry.approverId(),
            entry.deviceId() == null ? context.deviceId() : entry.deviceId(),
            entry.action(),
            entry.entity(),
            entry.entityId(),
            asJson(entry.before()),
            asJson(entry.after()),
            entry.reason()));
  }

  private String asJson(Object state) {
    return state == null ? null : json.writeValueAsString(state);
  }
}
