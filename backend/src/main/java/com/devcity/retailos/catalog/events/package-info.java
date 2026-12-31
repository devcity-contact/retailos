/**
 * Events this module publishes (CATL-09, ../Doc/modules.html#events): {@link
 * com.devcity.retailos.catalog.events.ProductChanged}, {@link
 * com.devcity.retailos.catalog.events.SkuChanged} and {@link
 * com.devcity.retailos.catalog.events.BarcodeChanged}. Each is published in the transaction of the
 * change, so it exists exactly when the change does, and carries ids and the new version, not the
 * values: the sync change log (PULL-01) and reporting read the values when they handle it. Public
 * to other modules (named interface {@code events}).
 */
@NamedInterface("events")
package com.devcity.retailos.catalog.events;

import org.springframework.modulith.NamedInterface;
