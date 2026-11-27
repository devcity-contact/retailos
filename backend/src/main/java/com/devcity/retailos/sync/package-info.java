/**
 * Sync module.
 *
 * <p>Serves /sync/v1 pull and push. No business rules: hands facts to the owning modules.
 *
 * <p>Owns tables: {@code sync_change_log}, {@code sync_cursor}, {@code sync_inbox}, {@code
 * catalog_snapshot}.
 *
 * <p>Offers no Java API to other modules; everything under {@code internal} is private.
 */
@ApplicationModule(displayName = "Sync")
package com.devcity.retailos.sync;

import org.springframework.modulith.ApplicationModule;
