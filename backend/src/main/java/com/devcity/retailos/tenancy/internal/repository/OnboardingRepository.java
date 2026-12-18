package com.devcity.retailos.tenancy.internal.repository;

import com.devcity.retailos.tenancy.internal.model.OnboardingStep;
import com.devcity.retailos.tenancy.internal.model.StepProgress;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The current shop's onboarding progress (BIZ-04, dd:onboarding_step): the steps it finished or
 * skipped. Each query names the shop the transaction is set to as well as relying on row-level
 * security (TNT-02).
 */
@Repository
public class OnboardingRepository {

  /** The shop the transaction is set to; null, matching nothing, without one. */
  private static final String CURRENT_SHOP =
      "nullif(current_setting('app.tenant_id', true), '')::uuid";

  private final JdbcClient jdbc;

  public OnboardingRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** The steps the current shop finished or skipped, with when. */
  public List<StepProgress> recorded() {
    return jdbc.sql(
            "select step, status, coalesce(updated_at, created_at) as at from onboarding_step"
                + " where tenant_id = "
                + CURRENT_SHOP)
        .query((row, n) ->
            new StepProgress(
                OnboardingStep.valueOf(row.getString("step")),
                row.getString("status"),
                row.getObject("at", OffsetDateTime.class).toInstant()))
        .list();
  }

  /** Records the step as done or skipped for the current shop, replacing what it was. */
  public void record(OnboardingStep step, String status, UUID by) {
    jdbc.sql(
            """
            insert into onboarding_step (tenant_id, step, status, created_by)
            values (%s, :step, :status, :by)
            on conflict (tenant_id, step) do update
               set status = excluded.status, version = onboarding_step.version + 1,
                   updated_at = now(), updated_by = :by
            """
                .formatted(CURRENT_SHOP))
        .param("step", step.name())
        .param("status", status)
        .param("by", by)
        .update();
  }
}
