package com.devcity.retailos.platform.job;

import com.devcity.retailos.platform.web.LogFields;
import com.devcity.retailos.platform.web.RequestContext;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs a job's work once per shop (CORE-13). For each tenant it puts a background {@link
 * RequestContext} with that tenant in place and only then starts a transaction, so the tenant is
 * set before any data is touched (INV-01; the transaction set-up reads it from the context,
 * TNT-02). Each shop has its own transaction: a failure rolls back that shop's work, is logged with
 * the tenant id, and the next shop goes ahead.
 *
 * <p>Each shop's work is a span of its own (OBS-02), {@code retailos.job.tenant}, inside the span
 * Spring starts for the job's run, so a trace shows every shop's part and which one failed; its log
 * lines carry the same trace and span ids.
 */
@Component
public class TenantJobRunner {

  private static final Logger log = LoggerFactory.getLogger(TenantJobRunner.class);

  /** The span of one shop's work in a job run (OBS-02). */
  static final String SPAN_NAME = "retailos.job.tenant";

  private final ObjectProvider<ActiveTenants> tenants;
  private final TransactionTemplate transactions;
  private final ObservationRegistry observations;

  public TenantJobRunner(
      ObjectProvider<ActiveTenants> tenants,
      PlatformTransactionManager transactionManager,
      ObjectProvider<ObservationRegistry> observations) {
    this.tenants = tenants;
    this.transactions = new TransactionTemplate(transactionManager);
    this.observations = observations.getIfAvailable(() -> ObservationRegistry.NOOP);
  }

  /**
   * Runs {@code work} for every active shop, each in its own transaction with the shop's tenant
   * set.
   *
   * @param job the job's name, as in its {@code @SchedulerLock}; written to every log line
   * @param work what to do for one shop; it gets the tenant id, which is also in {@link
   *     RequestContext#current()}
   * @return which shops it ran for and which of them failed
   */
  public JobRun forEachTenant(String job, Consumer<UUID> work) {
    List<UUID> ids = tenants.getIfAvailable(() -> List::of).ids();
    List<UUID> failed = new ArrayList<>();
    String previousJob = MDC.get(LogFields.JOB);
    MDC.put(LogFields.JOB, job);
    try {
      for (UUID tenantId : ids) {
        Observation span =
            Observation.createNotStarted(SPAN_NAME, observations)
                .contextualName(job)
                .lowCardinalityKeyValue(LogFields.JOB, job)
                .highCardinalityKeyValue(LogFields.TENANT_ID, tenantId.toString());
        span.observe(() ->
            RequestContext.forBackgroundWork(tenantId)
                .run(() -> {
                  try {
                    transactions.executeWithoutResult(status -> work.accept(tenantId));
                  } catch (RuntimeException e) {
                    failed.add(tenantId);
                    span.error(e);
                    log.error("Job failed for this tenant; the other tenants go ahead", e);
                  }
                }));
      }
      log.info("Job ran for {} tenants, {} failed", ids.size(), failed.size());
      return new JobRun(job, ids, failed);
    } finally {
      if (previousJob == null) {
        MDC.remove(LogFields.JOB);
      } else {
        MDC.put(LogFields.JOB, previousJob);
      }
    }
  }

  /**
   * What one run of a job did.
   *
   * @param job the job's name
   * @param tenants the shops it ran for, in order
   * @param failed the shops whose work failed and was rolled back
   */
  public record JobRun(String job, List<UUID> tenants, List<UUID> failed) {

    public JobRun {
      tenants = List.copyOf(tenants);
      failed = List.copyOf(failed);
    }
  }
}
