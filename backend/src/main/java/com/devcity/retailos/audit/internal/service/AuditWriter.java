package com.devcity.retailos.audit.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.audit.internal.repository.AuditLogRepository;
import com.devcity.retailos.platform.time.BusinessCalendar;
import com.devcity.retailos.platform.web.RequestContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes audit entries (AUDT-01) into the current shop's hash chain (AUDT-02). The shop, and by
 * default the actor and device, come from the {@link RequestContext}; {@code before} and {@code
 * after} are written as JSON by the application's own mapper.
 *
 * <p>{@link #record} writes in the caller's transaction. {@link #recordRegardless} waits until it
 * ends and writes in a transaction of its own: never inside it, where it would wait for the shop's
 * chain lock the caller may already hold.
 */
@Service
public class AuditWriter implements AuditApi {

  private static final Logger log = LoggerFactory.getLogger(AuditWriter.class);

  private final AuditLogRepository entries;
  private final JsonMapper json;
  private final BusinessCalendar calendar;
  private final TransactionTemplate alone;

  public AuditWriter(
      AuditLogRepository entries,
      JsonMapper json,
      BusinessCalendar calendar,
      PlatformTransactionManager transactions) {
    this.entries = entries;
    this.json = json;
    this.calendar = calendar;
    this.alone = new TransactionTemplate(transactions);
    this.alone.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  @Override
  @Transactional
  public void record(AuditEntry entry) {
    RequestContext context = shop();
    entries.append(written(entry, context));
  }

  @Override
  public void recordRegardless(AuditEntry entry) {
    RequestContext context = shop();
    AuditLogRepository.NewEntry written = written(entry, context);
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
              writeAlone(context, written);
            }
          });
    } else {
      writeAlone(context, written);
    }
  }

  private void writeAlone(RequestContext context, AuditLogRepository.NewEntry written) {
    try {
      context.run(() -> alone.executeWithoutResult(status -> entries.append(written)));
    } catch (RuntimeException e) {
      log.warn("The audit entry {} wasn't written", written.action(), e);
    }
  }

  private static RequestContext shop() {
    return RequestContext.current()
        .filter(current -> current.tenantId() != null)
        .orElseThrow(() -> new IllegalStateException("An audit entry needs a shop"));
  }

  /** The entry as it is written: the context's actor and device, and now, unless it says. */
  private AuditLogRepository.NewEntry written(AuditEntry entry, RequestContext context) {
    return new AuditLogRepository.NewEntry(
        entry.occurredAt() == null ? calendar.now() : entry.occurredAt(),
        entry.actorId() == null ? context.userId() : entry.actorId(),
        entry.approverId(),
        entry.deviceId() == null ? context.deviceId() : entry.deviceId(),
        entry.action(),
        entry.entity(),
        entry.entityId(),
        asJson(entry.before()),
        asJson(entry.after()),
        entry.reason());
  }

  private String asJson(Object state) {
    return state == null ? null : json.writeValueAsString(state);
  }
}
