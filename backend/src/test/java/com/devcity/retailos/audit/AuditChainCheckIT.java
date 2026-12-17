package com.devcity.retailos.audit;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.IntegrationTest;
import com.devcity.retailos.audit.internal.repository.AuditLogRepository;
import com.devcity.retailos.audit.internal.service.AuditChainJob;
import com.devcity.retailos.platform.job.ActiveTenants;
import com.devcity.retailos.platform.web.RequestContext;
import com.devcity.retailos.testdata.TestShop;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * AUDT-05: the nightly check finds where a shop's audit chain was changed or cut, and the job runs
 * it for every active shop and reports what it found.
 */
class AuditChainCheckIT extends IntegrationTest {

  @Autowired AuditApi audit;
  @Autowired AuditLogRepository entries;
  @Autowired AuditChainJob job;
  @Autowired ActiveTenants activeTenants;
  @Autowired MeterRegistry meters;

  TestShop shop;
  UUID nimal;
  List<Long> seqs;

  @BeforeEach
  void aShopWithThreeEntries() {
    shop = aShop("Chain check shop " + UUID.randomUUID());
    nimal = shop.user("Nimal Perera");
    for (int i = 1; i <= 3; i++) {
      UUID id = UUID.randomUUID();
      int n = i;
      RequestContext.forBackgroundWork(shop.tenant())
          .signedIn(shop.tenant(), nimal, null)
          .run(() ->
              new TransactionTemplate(transactionManager)
                  .executeWithoutResult(status ->
                      audit.record(
                          AuditEntry.of("role.changed", "role", id).after(Map.of("step", n)))));
    }
    seqs =
        jdbc.sql("select seq from audit_log where tenant_id = :t order by seq")
            .param("t", shop.tenant())
            .query(Long.class)
            .list();
  }

  List<Long> breaks() {
    return asApp(shop.tenant(), db -> entries.chainBreaks(10));
  }

  @Test
  void aWholeChainHasNoBreaks() {
    assertThat(breaks()).isEmpty();
  }

  @Test
  void aChangedEntryIsFoundWhereItWasChanged() {
    // The owner login can; the application's role can't (INV-09).
    jdbc.sql("update audit_log set after = '{\"step\": 99}' where tenant_id = :t and seq = :s")
        .param("t", shop.tenant())
        .param("s", seqs.get(1))
        .update();

    assertThat(breaks()).containsExactly(seqs.get(1));
  }

  @Test
  void aChangedReasonApproverOrBeforeIsFoundToo() {
    jdbc.sql("update audit_log set reason = 'Edited' where tenant_id = :t and seq = :s")
        .param("t", shop.tenant())
        .param("s", seqs.get(0))
        .update();
    jdbc.sql("update audit_log set approver_id = :u where tenant_id = :t and seq = :s")
        .param("u", nimal)
        .param("t", shop.tenant())
        .param("s", seqs.get(1))
        .update();
    jdbc.sql("update audit_log set before = '{\"step\": 0}' where tenant_id = :t and seq = :s")
        .param("t", shop.tenant())
        .param("s", seqs.get(2))
        .update();

    assertThat(breaks()).containsExactlyElementsOf(seqs);
  }

  @Test
  void aRemovedEntryIsFoundAtTheOneAfterIt() {
    jdbc.sql("delete from audit_log where tenant_id = :t and seq = :s")
        .param("t", shop.tenant())
        .param("s", seqs.get(1))
        .update();

    assertThat(breaks()).containsExactly(seqs.get(2));
  }

  @Test
  void theJobChecksEveryActiveShopAndReportsWhatItFound() {
    jdbc.sql("update audit_log set action = 'role.created' where tenant_id = :t and seq = :s")
        .param("t", shop.tenant())
        .param("s", seqs.getFirst())
        .update();

    int found = job.check();

    assertThat(found).isPositive();
    assertThat(meters.get("audit.chain.breaks").gauge().value()).isEqualTo(found);
  }

  @Test
  void aSuspendedShopIsNotAJobsToRun() {
    UUID suspended = newShop("Suspended shop " + UUID.randomUUID());
    jdbc.sql("update tenant set status = 'SUSPENDED' where id = :t").param("t", suspended).update();

    assertThat(activeTenants.ids()).contains(shop.tenant()).doesNotContain(suspended);
  }
}
