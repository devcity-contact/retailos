package com.devcity.retailos.iam;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.IntegrationTest;
import com.devcity.retailos.platform.money.Money;
import com.devcity.retailos.testdata.TestShop;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * AUTZ-05: {@link IamApi#limitsIn}, as later stages ask it, under row-level security: the most
 * generous limits of the roles someone holds in a branch.
 */
class LimitsInIT extends IntegrationTest {

  @Autowired IamApi access;

  TestShop shop;
  UUID colombo;
  UUID kandy;
  UUID till;
  UUID stock;
  UUID bare;

  @BeforeEach
  void aShopWithLimitedRoles() {
    shop = aShop("Limits shop " + UUID.randomUUID(), "CMB01");
    colombo = shop.branch();
    kandy = shop.branch("KDY01");
    till = shop.role("Till", "sale.create");
    stock = shop.role("Stock", "stock.adjust");
    bare = shop.role("Bare", "customer.edit");
    limit(till, "10", "2000", "PIN", "2000", "0");
    limit(stock, "0", "0", "NO", "0", "5000");
  }

  @Test
  void theMostGenerousOfTheRolesHeldInTheBranch() {
    UUID person = shop.user("Nimal");
    shop.grant(person, till, colombo);
    shop.grant(person, stock, null);

    RoleLimits inColombo = limitsIn(person, colombo);
    RoleLimits inKandy = limitsIn(person, kandy);

    assertThat(inColombo.discountMaxPct()).isEqualByComparingTo("10");
    assertThat(inColombo.discountAbove()).isEqualTo(RoleLimits.Above.PIN);
    assertThat(inColombo.refundMaxAmount()).isEqualTo(Money.of("2000"));
    assertThat(inColombo.adjustMaxValue()).isEqualTo(Money.of("5000"));
    // In Kandy only the every-branch stock role counts.
    assertThat(inKandy.discountMaxPct()).isEqualByComparingTo("0");
    assertThat(inKandy.discountAbove()).isEqualTo(RoleLimits.Above.NO);
    assertThat(inKandy.adjustMaxValue()).isEqualTo(Money.of("5000"));
  }

  @Test
  void aRoleWithoutLimitsAndNoRoleAreTheStrictest() {
    UUID withBare = shop.user("Bare");
    shop.grant(withBare, bare, null);
    UUID withNone = shop.user("None");

    assertThat(limitsIn(withBare, colombo)).isEqualTo(RoleLimits.STRICTEST);
    assertThat(limitsIn(withNone, colombo)).isEqualTo(RoleLimits.STRICTEST);
  }

  @Test
  void someoneTurnedOffHasTheStrictest() {
    UUID person = shop.user("Off");
    shop.grant(person, till, null);
    jdbc.sql("update app_user set active = false where id = :id").param("id", person).update();

    assertThat(limitsIn(person, colombo)).isEqualTo(RoleLimits.STRICTEST);
  }

  RoleLimits limitsIn(UUID user, UUID branch) {
    return asApp(shop.tenant(), db -> access.limitsIn(user, branch));
  }

  void limit(UUID role, String pct, String discount, String above, String refund, String adjust) {
    jdbc.sql(
            """
            insert into role_limit (tenant_id, role_id, discount_max_pct, discount_max_amount,
                                    discount_above, refund_max_amount, adjust_max_value)
            values (:t, :r, cast(:pct as numeric), cast(:discount as numeric), :above,
                    cast(:refund as numeric), cast(:adjust as numeric))
            """)
        .param("t", shop.tenant())
        .param("r", role)
        .param("pct", pct)
        .param("discount", discount)
        .param("above", above)
        .param("refund", refund)
        .param("adjust", adjust)
        .update();
  }
}
