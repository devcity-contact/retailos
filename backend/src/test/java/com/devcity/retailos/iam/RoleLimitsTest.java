package com.devcity.retailos.iam;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.iam.RoleLimits.Above;
import com.devcity.retailos.platform.money.Money;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** AUTZ-05: someone with several roles in a branch gets the most generous of their limits. */
class RoleLimitsTest {

  static final RoleLimits CASHIER =
      new RoleLimits(
          new BigDecimal("10.00"), Money.of("2000"), Above.PIN, Money.of("2000"), Money.ZERO);
  static final RoleLimits STOCK_KEEPER =
      new RoleLimits(BigDecimal.ZERO, Money.ZERO, Above.NO, Money.ZERO, Money.of("5000"));
  static final RoleLimits OWNER =
      new RoleLimits(new BigDecimal("100.00"), null, Above.PIN, null, null);

  @Test
  void noRolesIsTheStrictest() {
    assertThat(RoleLimits.mostGenerous(List.of())).isEqualTo(RoleLimits.STRICTEST);
  }

  @Test
  void theHighestOfEachLimit() {
    RoleLimits both = RoleLimits.mostGenerous(List.of(CASHIER, STOCK_KEEPER));

    assertThat(both.discountMaxPct()).isEqualByComparingTo("10");
    assertThat(both.discountMaxAmount()).isEqualTo(Money.of("2000"));
    assertThat(both.refundMaxAmount()).isEqualTo(Money.of("2000"));
    assertThat(both.adjustMaxValue()).isEqualTo(Money.of("5000"));
  }

  @Test
  void aManagersPinIfAnyRoleAllowsIt() {
    assertThat(RoleLimits.mostGenerous(List.of(STOCK_KEEPER)).discountAbove()).isEqualTo(Above.NO);
    assertThat(RoleLimits.mostGenerous(List.of(STOCK_KEEPER, CASHIER)).discountAbove())
        .isEqualTo(Above.PIN);
  }

  @Test
  void noLimitBeatsAnyLimit() {
    RoleLimits both = RoleLimits.mostGenerous(List.of(CASHIER, OWNER));

    assertThat(both.discountMaxAmount()).isNull();
    assertThat(both.refundMaxAmount()).isNull();
    assertThat(both.adjustMaxValue()).isNull();
    assertThat(both.discountMaxPct()).isEqualByComparingTo("100");
  }
}
