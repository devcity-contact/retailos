package com.devcity.retailos.iam;

import com.devcity.retailos.platform.money.Money;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.Objects;

/**
 * How far someone may go on their own before a manager approves (AUTZ-05,
 * ../Doc/security.html#rbac, A-32): what their roles allow in a branch. Later stages check them:
 * discounts at the till (BR-01), refunds (RTRN-02) and stock adjustments (STCK-07), on the register
 * and again on the server.
 *
 * <p>People who may approve ({@code sale.discount.override}, {@code refund.create.above_limit})
 * aren't held to these; the stage checks that permission first.
 *
 * @param discountMaxPct the largest discount on a line, in percent (0 to 100)
 * @param discountMaxAmount the largest discount on a line as an amount; {@code null}: only the
 *     percent applies
 * @param discountAbove what happens above the discount limit
 * @param refundMaxAmount the largest refund on one return; {@code null}: no limit
 * @param adjustMaxValue the largest stock adjustment, valued at cost; {@code null}: no limit
 */
public record RoleLimits(
    BigDecimal discountMaxPct,
    Money discountMaxAmount,
    Above discountAbove,
    Money refundMaxAmount,
    Money adjustMaxValue) {

  /** Above a discount limit: a manager approves with their PIN, or it isn't allowed at all. */
  public enum Above {
    PIN,
    NO
  }

  /** For a role with no limits stored, and someone with no role: nothing above zero alone. */
  public static final RoleLimits STRICTEST =
      new RoleLimits(BigDecimal.ZERO, Money.ZERO, Above.PIN, Money.ZERO, Money.ZERO);

  public RoleLimits {
    Objects.requireNonNull(discountMaxPct, "discountMaxPct");
    Objects.requireNonNull(discountAbove, "discountAbove");
  }

  /**
   * The most generous of several roles' limits, for someone who holds them all in a branch: the
   * highest of each, no limit if any role has none, and a manager's PIN if any role allows one.
   * {@link #STRICTEST} for none.
   */
  public static RoleLimits mostGenerous(Collection<RoleLimits> limits) {
    if (limits.isEmpty()) {
      return STRICTEST;
    }
    BigDecimal pct = BigDecimal.ZERO;
    boolean pin = false;
    Money discount = Money.ZERO;
    Money refund = Money.ZERO;
    Money adjust = Money.ZERO;
    for (RoleLimits each : limits) {
      pct = pct.max(each.discountMaxPct());
      pin |= each.discountAbove() == Above.PIN;
      discount = higher(discount, each.discountMaxAmount());
      refund = higher(refund, each.refundMaxAmount());
      adjust = higher(adjust, each.adjustMaxValue());
    }
    return new RoleLimits(pct, discount, pin ? Above.PIN : Above.NO, refund, adjust);
  }

  /** The higher of two limits, where {@code null} is no limit at all. */
  private static Money higher(Money a, Money b) {
    if (a == null || b == null) {
      return null;
    }
    return a.compareTo(b) >= 0 ? a : b;
  }
}
