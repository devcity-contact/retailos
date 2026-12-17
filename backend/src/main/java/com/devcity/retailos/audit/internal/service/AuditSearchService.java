package com.devcity.retailos.audit.internal.service;

import com.devcity.retailos.audit.internal.model.AuditFilter;
import com.devcity.retailos.audit.internal.model.AuditRecord;
import com.devcity.retailos.audit.internal.repository.AuditLogRepository;
import com.devcity.retailos.platform.error.InvalidField;
import com.devcity.retailos.platform.error.InvalidRequestException;
import com.devcity.retailos.platform.paging.Page;
import com.devcity.retailos.platform.paging.PageParams;
import com.devcity.retailos.platform.paging.Sorting;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Searching the current shop's audit log (AUDT-04, ../Doc/security.html#audit, screen A-87): newest
 * first by default, in keyset pages. Read-only: entries are never changed (INV-09).
 */
@Service
public class AuditSearchService {

  /**
   * The log's order: newest recorded first unless asked otherwise, or by when it happened; the
   * chain position breaks ties.
   */
  public static final Sorting<AuditRecord> SORTING =
      Sorting.of(AuditRecord.class)
          .field("recordedAt", "l.created_at", Instant.class, AuditRecord::recordedAt)
          .field("occurredAt", "l.occurred_at", Instant.class, AuditRecord::occurredAt)
          .tieBreaker("seq", "l.seq", Long.class, AuditRecord::seq)
          .defaultSort("-recordedAt");

  private final AuditLogRepository entries;

  public AuditSearchService(AuditLogRepository entries) {
    this.entries = entries;
  }

  /**
   * One page of the entries that match.
   *
   * @throws InvalidRequestException {@code INVALID} on {@code to} when it isn't after {@code from}
   */
  @Transactional(readOnly = true)
  public Page<AuditRecord> search(AuditFilter filter, PageParams params) {
    if (filter.from() != null && filter.to() != null && !filter.to().isAfter(filter.from())) {
      throw new InvalidRequestException("to", InvalidField.INVALID);
    }
    var query = SORTING.query(params);
    return query.page(entries.page(filter, query));
  }
}
