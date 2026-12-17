package com.devcity.retailos.audit.internal.web;

import com.devcity.retailos.audit.internal.model.AuditFilter;
import com.devcity.retailos.audit.internal.model.AuditRecord;
import com.devcity.retailos.audit.internal.service.AuditSearchService;
import com.devcity.retailos.platform.paging.Page;
import com.devcity.retailos.platform.paging.PageParams;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Searching the audit log, for screen A-87 (AUDT-04, ../Doc/security.html#audit). It needs {@code
 * audit.view} in every branch: an entry names no branch, so the log is the whole shop's. People are
 * ids; the log never holds names.
 */
@RestController
@Validated
class AuditController {

  private final AuditSearchService search;
  private final JsonMapper json;

  AuditController(AuditSearchService search, JsonMapper json) {
    this.search = search;
    this.json = json;
  }

  @GetMapping(path = "/api/v1/audit", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("hasPermission('*', 'audit.view')")
  public Page<AuditEntryView> searchAudit(
      @Valid @ParameterObject PageParams page,
      @RequestParam(required = false) @Size(max = 50) String entity,
      @RequestParam(required = false) UUID entityId,
      @RequestParam(required = false) UUID actorId,
      @RequestParam(required = false) @Size(max = 100) String action,
      @RequestParam(required = false) Instant from,
      @RequestParam(required = false) Instant to) {
    return search
        .search(new AuditFilter(entity, entityId, actorId, action, from, to), page)
        .map(this::view);
  }

  private AuditEntryView view(AuditRecord entry) {
    return new AuditEntryView(
        entry.seq(),
        entry.recordedAt(),
        entry.occurredAt(),
        entry.actorId(),
        entry.approverId(),
        entry.deviceId(),
        entry.action(),
        entry.entity(),
        entry.entityId(),
        entry.before() == null ? null : json.readTree(entry.before()),
        entry.after() == null ? null : json.readTree(entry.after()),
        entry.reason());
  }

  /**
   * One entry of the audit log.
   *
   * @param seq its place in the shop's chain
   * @param recordedAt when the server added it
   * @param occurredAt when it happened: earlier than recordedAt for what a register did offline
   * @param actorId who did it; absent for the system
   * @param approverId the manager who approved it, if one did
   * @param deviceId the register it was done on, if any
   * @param action what happened, e.g. {@code role.changed}
   * @param entity the kind of thing it happened to, e.g. {@code role}
   * @param before the thing's state before, as stored
   * @param after the thing's state after, as stored
   * @param reason why, when the person gave a reason
   */
  record AuditEntryView(
      long seq,
      Instant recordedAt,
      Instant occurredAt,
      UUID actorId,
      UUID approverId,
      UUID deviceId,
      String action,
      String entity,
      UUID entityId,
      JsonNode before,
      JsonNode after,
      String reason) {}
}
