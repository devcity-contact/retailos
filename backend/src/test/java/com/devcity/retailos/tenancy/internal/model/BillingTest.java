package com.devcity.retailos.tenancy.internal.model;

import static com.devcity.retailos.tenancy.TenantStatus.ACTIVE;
import static com.devcity.retailos.tenancy.TenantStatus.GRACE;
import static com.devcity.retailos.tenancy.TenantStatus.LOCKED;
import static com.devcity.retailos.tenancy.TenantStatus.SUSPENDED;
import static com.devcity.retailos.tenancy.TenantStatus.TRIAL;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** The trial and late-payment rules of ../Doc/plans.html#billing (BIZ-07). */
class BillingTest {

  static final LocalDate PAID_UNTIL = LocalDate.of(2027, 1, 31);

  @Test
  void theTrialLasts30Days() {
    assertThat(Billing.trialEnd(LocalDate.of(2026, 12, 18))).isEqualTo(LocalDate.of(2027, 1, 17));
  }

  @Test
  void untilPaidUntilAShopKeepsItsStatus() {
    assertThat(Billing.statusOn(TRIAL, PAID_UNTIL, PAID_UNTIL)).isEqualTo(TRIAL);
    assertThat(Billing.statusOn(ACTIVE, PAID_UNTIL, PAID_UNTIL.minusDays(10))).isEqualTo(ACTIVE);
  }

  @Test
  void theDayAfterItIsInGraceFor14Days() {
    assertThat(Billing.statusOn(TRIAL, PAID_UNTIL, PAID_UNTIL.plusDays(1))).isEqualTo(GRACE);
    assertThat(Billing.statusOn(ACTIVE, PAID_UNTIL, PAID_UNTIL.plusDays(14))).isEqualTo(GRACE);
    assertThat(Billing.graceEnd(PAID_UNTIL)).isEqualTo(PAID_UNTIL.plusDays(14));
  }

  @Test
  void afterTheGraceItIsLocked() {
    assertThat(Billing.statusOn(GRACE, PAID_UNTIL, PAID_UNTIL.plusDays(15))).isEqualTo(LOCKED);
    assertThat(Billing.statusOn(ACTIVE, PAID_UNTIL, PAID_UNTIL.plusDays(90)))
        .as("a job that missed days catches up")
        .isEqualTo(LOCKED);
  }

  @Test
  void payingAgainMakesItActive() {
    assertThat(Billing.statusOn(LOCKED, PAID_UNTIL, PAID_UNTIL.minusDays(1))).isEqualTo(ACTIVE);
    assertThat(Billing.statusOn(GRACE, PAID_UNTIL, PAID_UNTIL)).isEqualTo(ACTIVE);
    assertThat(Billing.statusOn(LOCKED, PAID_UNTIL, PAID_UNTIL.plusDays(3)))
        .as("paid until a date already past: back in grace")
        .isEqualTo(GRACE);
  }

  @Test
  void aSuspendedShopOrOneWithoutADateStaysAsItIs() {
    assertThat(Billing.statusOn(SUSPENDED, PAID_UNTIL, PAID_UNTIL.plusDays(90)))
        .isEqualTo(SUSPENDED);
    assertThat(Billing.statusOn(TRIAL, null, PAID_UNTIL)).isEqualTo(TRIAL);
  }
}
