/**
 * Scheduled jobs (CORE-13, ../Doc/tech-stack.html): Spring's {@code @Scheduled}, with ShedLock so a
 * job runs on only one instance at a time, and {@link
 * com.devcity.retailos.platform.job.TenantJobRunner} for jobs that work on each shop's data.
 *
 * <h2>Writing a job</h2>
 *
 * <pre>{@code
 * // inventory/internal/service/ExpiryAlertJob.java
 * @Scheduled(cron = "0 30 6 * * *", zone = "Asia/Colombo")
 * @SchedulerLock(name = "inventory.expiry-alerts", lockAtMostFor = "PT30M")
 * void run() {
 *   jobs.forEachTenant("inventory.expiry-alerts", tenantId -> alerts.raiseNearExpiry());
 * }
 * }</pre>
 *
 * <ul>
 *   <li>Every {@code @Scheduled} method also has {@code @SchedulerLock} with a unique name, {@code
 *       "<module>.<what it does>"}. The lock is a row in {@code shedlock}, so a second instance
 *       skips the run instead of doing it twice. {@code lockAtMostFor} is longer than the job ever
 *       takes: after it the lock is released even if the instance died holding it. ArchUnit checks
 *       that the lock is there ({@code scheduled-jobs-are-locked}).
 *   <li>A job that touches shop data runs it through {@link
 *       com.devcity.retailos.platform.job.TenantJobRunner#forEachTenant}: the shop's tenant is set
 *       before its transaction starts, so row-level security applies (INV-01), and a failure in one
 *       shop doesn't stop the others. Never loop over tenants by hand.
 *   <li>Safe to run again: a job can be cut off by a deploy and run again from the start, so it
 *       picks up where the data says it is, not where it was told.
 *   <li>Times of day are in the business time zone ({@code zone = "Asia/Colombo"}, INV-15).
 * </ul>
 *
 * <p>{@code retailos.jobs.enabled: false} turns the scheduler off on an instance, e.g. a second API
 * instance when one worker instance runs the jobs.
 */
package com.devcity.retailos.platform.job;
