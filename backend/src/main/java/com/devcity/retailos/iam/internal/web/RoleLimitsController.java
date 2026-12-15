package com.devcity.retailos.iam.internal.web;

import com.devcity.retailos.iam.RoleLimits;
import com.devcity.retailos.iam.internal.model.StoredRoleLimits;
import com.devcity.retailos.iam.internal.service.RoleLimitService;
import com.devcity.retailos.platform.money.Money;
import com.devcity.retailos.platform.web.ETags;
import com.devcity.retailos.platform.web.ExpectedVersion;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * The limits per role, for screen A-32 (AUTZ-05, ../Doc/security.html#rbac): how far each role's
 * holders may discount, refund and adjust stock before a manager approves.
 *
 * <ul>
 *   <li>{@code GET /api/v1/role-limits}: for anyone who manages users somewhere.
 *   <li>{@code PUT /api/v1/role-limits/{roleId}}: for whoever manages users in every branch.
 * </ul>
 */
@RestController
class RoleLimitsController {

  private final RoleLimitService limits;

  RoleLimitsController(RoleLimitService limits) {
    this.limits = limits;
  }

  @GetMapping(path = "/api/v1/role-limits", produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("hasPermission('any', 'user.manage')")
  public List<RoleLimitsView> all() {
    return limits.all().stream().map(RoleLimitsView::of).toList();
  }

  @PutMapping(
      path = "/api/v1/role-limits/{roleId}",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  @PreAuthorize("hasPermission('*', 'user.manage')")
  public ResponseEntity<RoleLimitsView> change(
      @AuthenticationPrincipal SignedInUser user,
      @PathVariable UUID roleId,
      @RequestHeader(HttpHeaders.IF_MATCH) ExpectedVersion expected,
      @Valid @RequestBody RoleLimitsRequest request) {
    StoredRoleLimits saved = limits.change(user.userId(), roleId, expected, request.limits());
    return ETags.ok(RoleLimitsView.of(saved), saved.version());
  }

  /**
   * A role's new limits.
   *
   * @param discountMaxPct the largest discount on a line, in percent, 0 to 100
   * @param discountMaxAmount the largest discount on a line as an amount; none: only the percent
   * @param discountAbove above the discount limit: PIN (a manager approves) or NO
   * @param refundMaxAmount the largest refund on one return; none: no limit
   * @param adjustMaxValue the largest stock adjustment at cost; none: no limit
   */
  record RoleLimitsRequest(
      @NotNull @DecimalMin("0") @DecimalMax("100") @Digits(integer = 3, fraction = 2) BigDecimal discountMaxPct,
      Money discountMaxAmount,
      @NotNull RoleLimits.Above discountAbove,
      Money refundMaxAmount,
      Money adjustMaxValue) {

    RoleLimits limits() {
      return new RoleLimits(
          discountMaxPct, discountMaxAmount, discountAbove, refundMaxAmount, adjustMaxValue);
    }
  }

  /**
   * One role's limits; an amount that is absent has no limit.
   *
   * @param version send it back as If-Match to change them
   */
  record RoleLimitsView(
      UUID roleId,
      String roleName,
      boolean builtIn,
      BigDecimal discountMaxPct,
      Money discountMaxAmount,
      RoleLimits.Above discountAbove,
      Money refundMaxAmount,
      Money adjustMaxValue,
      long version) {

    static RoleLimitsView of(StoredRoleLimits stored) {
      RoleLimits limits = stored.limits();
      return new RoleLimitsView(
          stored.roleId(),
          stored.roleName(),
          stored.builtIn(),
          limits.discountMaxPct(),
          limits.discountMaxAmount(),
          limits.discountAbove(),
          limits.refundMaxAmount(),
          limits.adjustMaxValue(),
          stored.version());
    }
  }
}
