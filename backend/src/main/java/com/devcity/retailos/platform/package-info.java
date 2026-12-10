/**
 * Platform: the shared kernel every module may use.
 *
 * <p>Money and quantity types, ids, clock and business date, JSON settings, error responses,
 * request context, logging, domain events, security plumbing and the tenant-aware transaction
 * set-up (build-order tasks CORE-01 to CORE-14). No business rules. Its only table is Spring
 * Modulith's {@code event_publication}, the outbox behind domain events (CORE-12).
 *
 * <p>An open module: all of its packages are visible to every other module.
 */
@ApplicationModule(displayName = "Platform (shared kernel)", type = ApplicationModule.Type.OPEN)
package com.devcity.retailos.platform;

import org.springframework.modulith.ApplicationModule;
