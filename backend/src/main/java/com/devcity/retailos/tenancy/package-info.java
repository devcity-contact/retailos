/**
 * Tenancy module.
 *
 * <p>Sets app.tenant_id for row-level security; plans and limits (PLAN-001).
 *
 * <p>Owns tables: {@code tenant}, {@code tenant_module}, {@code branch}, {@code register}, {@code
 * receipt_settings}, {@code tenant_logo}, {@code onboarding_step}.
 *
 * <p>Other modules use it only through {@code TenancyApi} in this package (INV-08). Everything
 * under {@code internal} is private.
 */
@ApplicationModule(displayName = "Tenancy")
package com.devcity.retailos.tenancy;

import org.springframework.modulith.ApplicationModule;
