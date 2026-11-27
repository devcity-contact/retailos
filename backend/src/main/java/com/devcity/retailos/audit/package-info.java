/**
 * Audit module.
 *
 * <p>Hash-chained, append-only audit log (INV-09).
 *
 * <p>Owns tables: {@code audit_log}.
 *
 * <p>Other modules use it only through {@code AuditApi} in this package (INV-08). Everything under
 * {@code internal} is private.
 */
@ApplicationModule(displayName = "Audit")
package com.devcity.retailos.audit;

import org.springframework.modulith.ApplicationModule;
