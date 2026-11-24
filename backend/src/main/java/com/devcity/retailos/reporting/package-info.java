/**
 * Reporting module.
 *
 * <p>Read-only: reads the reporting views of every module.
 *
 * <p>Owns tables: {@code mv_daily_sales}, {@code mv_stock_valuation}, {@code mv_expiry}.
 *
 * <p>Offers no Java API to other modules; everything under {@code internal} is private.
 */
@ApplicationModule(displayName = "Reporting")
package com.devcity.retailos.reporting;

import org.springframework.modulith.ApplicationModule;
