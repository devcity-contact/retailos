package com.devcity.archfixture.sales.events;

import com.devcity.retailos.platform.event.DomainEvent;
import java.time.Instant;
import java.util.UUID;

/** Good: a domain event, used by the bad listeners in VisitStatsListener. */
public record SaleVoided(UUID eventId, Instant occurredAt, UUID tenantId, UUID saleId)
    implements DomainEvent {}
