/**
 * How modules store data (DB-12, ../Doc/tech-stack.html): JPA entities for master data extend
 * {@link com.devcity.retailos.platform.persistence.TenantEntity}; facts and reports use {@code
 * JdbcClient} with exact SQL. Every transaction has the shop set for row-level security by {@code
 * platform.database.TenantTransactionManager} (TNT-02).
 *
 * <h2>Master data: a JPA entity</h2>
 *
 * <p>The example to copy is the catalog's {@code Brand} and {@code BrandRepository}:
 *
 * <ul>
 *   <li>The entity lives in {@code <module>/internal/model}, extends {@code TenantEntity}, maps
 *       only its own columns with {@code @Column(name = …)}, and changes through methods that keep
 *       its rules ({@code rename}, {@code archive}), not setters. A {@code timestamptz} column has
 *       {@code columnDefinition = "timestamptz"}, so Hibernate's start-up check ({@code ddl-auto:
 *       validate}) matches it.
 *   <li>The repository lives in {@code <module>/internal/repository} and extends {@code
 *       JpaRepository}. It never filters by tenant: row-level security does.
 *   <li>Master data is archived, never deleted, once anything points to it.
 * </ul>
 *
 * <h2>Facts and reports: JdbcClient</h2>
 *
 * <p>The example to copy is the inventory's {@code StockLedgerRepository}:
 *
 * <ul>
 *   <li>Facts are only ever inserted (INV-02, INV-04), with {@code tenant_id} taken from the
 *       transaction ({@code nullif(current_setting('app.tenant_id', true), '')::uuid}), so the code
 *       can't put a row in another shop.
 *   <li>Money and quantities go in as {@code BigDecimal} from {@code Money} and {@code Quantity}
 *       (INV-03), times as {@code OffsetDateTime} in UTC (INV-15).
 * </ul>
 */
package com.devcity.retailos.platform.persistence;
