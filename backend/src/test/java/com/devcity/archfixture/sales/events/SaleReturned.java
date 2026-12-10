package com.devcity.archfixture.sales.events;

import java.util.UUID;

/** Bad (events-are-domain-events): an event without an event id. */
public record SaleReturned(UUID returnId) {}
