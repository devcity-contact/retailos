package com.devcity.retailos.platform.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.platform.job.TenantJobRunner.JobRun;
import com.devcity.retailos.platform.web.LogFields;
import com.devcity.retailos.platform.web.RequestContext;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

/**
 * CORE-13: a tenant-aware job runs once per shop, with the shop's tenant in place before its
 * transaction starts (INV-01), and a failure in one shop rolls back only that shop's work.
 */
class TenantJobRunnerTest {

  static final UUID SHOP_A = UUID.fromString("0193f6c2-0000-7000-8000-00000000000a");
  static final UUID SHOP_B = UUID.fromString("0193f6c2-0000-7000-8000-00000000000b");
  static final UUID SHOP_C = UUID.fromString("0193f6c2-0000-7000-8000-00000000000c");

  final RecordingTransactions transactions = new RecordingTransactions();

  @AfterEach
  void clear() {
    MDC.clear();
  }

  @Test
  void setsEachShopsTenantBeforeItsTransactionStarts() {
    List<UUID> seenInWork = new ArrayList<>();
    List<String> logTenants = new ArrayList<>();

    JobRun run =
        runner(SHOP_A, SHOP_B)
            .forEachTenant(
                "test.job",
                tenantId -> {
                  seenInWork.add(RequestContext.current().orElseThrow().tenantId());
                  logTenants.add(MDC.get(LogFields.TENANT_ID) + " " + MDC.get(LogFields.JOB));
                });

    assertThat(transactions.begunFor).containsExactly(SHOP_A, SHOP_B);
    assertThat(transactions.outcomes).containsExactly("commit", "commit");
    assertThat(seenInWork).containsExactly(SHOP_A, SHOP_B);
    assertThat(logTenants).containsExactly(SHOP_A + " test.job", SHOP_B + " test.job");
    assertThat(run.tenants()).containsExactly(SHOP_A, SHOP_B);
    assertThat(run.failed()).isEmpty();
  }

  @Test
  void aFailingShopIsRolledBackAndTheOthersGoAhead() {
    List<UUID> done = new ArrayList<>();

    JobRun run =
        runner(SHOP_A, SHOP_B, SHOP_C)
            .forEachTenant(
                "test.job",
                tenantId -> {
                  if (tenantId.equals(SHOP_B)) {
                    throw new IllegalStateException("shop B's data is broken");
                  }
                  done.add(tenantId);
                });

    assertThat(done).containsExactly(SHOP_A, SHOP_C);
    assertThat(transactions.outcomes).containsExactly("commit", "rollback", "commit");
    assertThat(run.failed()).containsExactly(SHOP_B);
  }

  @Test
  void eachShopGetsItsOwnRequestIdAndNothingIsLeftBehind() {
    List<String> requestIds = new ArrayList<>();
    MDC.put(LogFields.REQUEST_ID, "scheduler");

    runner(SHOP_A, SHOP_B)
        .forEachTenant(
            "test.job",
            tenantId -> requestIds.add(RequestContext.current().orElseThrow().requestId()));

    assertThat(requestIds).doesNotHaveDuplicates().doesNotContain("scheduler");
    assertThat(RequestContext.current()).isEmpty();
    assertThat(MDC.get(LogFields.REQUEST_ID)).isEqualTo("scheduler");
    assertThat(MDC.get(LogFields.TENANT_ID)).isNull();
    assertThat(MDC.get(LogFields.JOB)).isNull();
  }

  @Test
  void withoutTenancyThereAreNoShopsToRunFor() {
    var factory = new DefaultListableBeanFactory();
    var runner =
        new TenantJobRunner(
            factory.getBeanProvider(ActiveTenants.class),
            transactions,
            factory.getBeanProvider(ObservationRegistry.class));

    JobRun run = runner.forEachTenant("test.job", tenantId -> {});

    assertThat(run.tenants()).isEmpty();
    assertThat(transactions.begunFor).isEmpty();
  }

  @Test
  void eachShopsWorkIsASpanOfItsOwn() {
    List<String> spans = new ArrayList<>();
    ObservationRegistry observations = ObservationRegistry.create();
    observations
        .observationConfig()
        .observationHandler(
            new ObservationHandler<>() {
              @Override
              public boolean supportsContext(Observation.Context context) {
                return true;
              }

              @Override
              public void onStop(Observation.Context context) {
                spans.add(
                    context.getName()
                        + " "
                        + context.getLowCardinalityKeyValue(LogFields.JOB).getValue()
                        + " "
                        + context.getHighCardinalityKeyValue(LogFields.TENANT_ID).getValue()
                        + " "
                        + (context.getError() == null ? "ok" : "failed"));
              }
            });
    var factory = new DefaultListableBeanFactory();
    factory.registerSingleton("activeTenants", (ActiveTenants) () -> List.of(SHOP_A, SHOP_B));
    factory.registerSingleton("observations", observations);
    var runner =
        new TenantJobRunner(
            factory.getBeanProvider(ActiveTenants.class),
            transactions,
            factory.getBeanProvider(ObservationRegistry.class));

    runner.forEachTenant(
        "test.job",
        tenantId -> {
          if (tenantId.equals(SHOP_B)) {
            throw new IllegalStateException("shop B fails");
          }
        });

    assertThat(spans)
        .containsExactly(
            TenantJobRunner.SPAN_NAME + " test.job " + SHOP_A + " ok",
            TenantJobRunner.SPAN_NAME + " test.job " + SHOP_B + " failed");
  }

  TenantJobRunner runner(UUID... shops) {
    var factory = new DefaultListableBeanFactory();
    factory.registerSingleton("activeTenants", (ActiveTenants) () -> List.of(shops));
    return new TenantJobRunner(
        factory.getBeanProvider(ActiveTenants.class),
        transactions,
        factory.getBeanProvider(ObservationRegistry.class));
  }

  /** Records which tenant was in the context when each transaction began, and how it ended. */
  static class RecordingTransactions extends AbstractPlatformTransactionManager {

    private static final long serialVersionUID = 1L;

    final transient List<UUID> begunFor = new ArrayList<>();
    final transient List<String> outcomes = new ArrayList<>();

    @Override
    protected Object doGetTransaction() {
      return new Object();
    }

    @Override
    protected void doBegin(Object transaction, TransactionDefinition definition) {
      begunFor.add(RequestContext.current().map(RequestContext::tenantId).orElse(null));
    }

    @Override
    protected void doCommit(DefaultTransactionStatus status) {
      outcomes.add("commit");
    }

    @Override
    protected void doRollback(DefaultTransactionStatus status) {
      outcomes.add("rollback");
    }
  }
}
