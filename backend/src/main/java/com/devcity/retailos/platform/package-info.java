/**
 * Platform: the shared kernel every module may use.
 *
 * <p>Money and quantity types, ids, clock and business date, JSON settings, error responses,
 * request context, logging, security plumbing and the tenant-aware transaction set-up (build-order
 * tasks CORE-01 to CORE-14). No business rules and no tables of its own.
 *
 * <p>An open module: all of its packages are visible to every other module.
 */
@ApplicationModule(displayName = "Platform (shared kernel)", type = ApplicationModule.Type.OPEN)
package com.devcity.retailos.platform;

import org.springframework.modulith.ApplicationModule;
