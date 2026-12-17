package com.devcity.retailos.iam.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.iam.RoleLimits;
import com.devcity.retailos.iam.internal.model.StoredRoleLimits;
import com.devcity.retailos.iam.internal.repository.RoleLimitRepository;
import com.devcity.retailos.platform.error.CommonError;
import com.devcity.retailos.platform.error.DomainException;
import com.devcity.retailos.platform.error.InvalidField;
import com.devcity.retailos.platform.error.InvalidRequestException;
import com.devcity.retailos.platform.money.Money;
import com.devcity.retailos.platform.web.ExpectedVersion;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The limits of the shop's roles (AUTZ-05, ../Doc/security.html#rbac, A-32): how far each role's
 * holders may discount, refund and adjust stock alone. Built-in roles' limits are the shop's to
 * change too: they are a policy, not a permission. Who may change them is the endpoint's
 * {@code @PreAuthorize} ({@code user.manage} in every branch). Registers get them through sync, and
 * the audit entries come with AUDT-03.
 */
@Service
public class RoleLimitService {

  private final RoleLimitRepository limits;

  private final AuditApi audit;

  public RoleLimitService(RoleLimitRepository limits, AuditApi audit) {
    this.limits = limits;
    this.audit = audit;
  }

  @Transactional(readOnly = true)
  public List<StoredRoleLimits> all() {
    return limits.all();
  }

  /**
   * Sets a role's limits.
   *
   * @throws DomainException {@code 404 REQ-001} for a role the shop doesn't have, {@code 412
   *     REQ-006} if its limits changed since the caller read them
   * @throws InvalidRequestException {@code TOO_SMALL} on a negative amount
   */
  @Transactional
  public StoredRoleLimits change(
      UUID by, UUID roleId, ExpectedVersion expected, RoleLimits wanted) {
    List<InvalidField> invalid = new ArrayList<>();
    notNegative(invalid, "discountMaxAmount", wanted.discountMaxAmount());
    notNegative(invalid, "refundMaxAmount", wanted.refundMaxAmount());
    notNegative(invalid, "adjustMaxValue", wanted.adjustMaxValue());
    if (!invalid.isEmpty()) {
      throw new InvalidRequestException(invalid);
    }
    StoredRoleLimits current =
        limits.of(roleId).orElseThrow(() -> new DomainException(CommonError.NOT_FOUND));
    expected.check(current.version());
    if (!limits.save(roleId, expected.version(), wanted, by)) {
      throw new DomainException(CommonError.CHANGED);
    }
    StoredRoleLimits saved = limits.of(roleId).orElseThrow();
    audit.record(
        AuditEntry.of("role_limits.changed", "role", roleId)
            .before(current.limits())
            .after(saved.limits()));
    return saved;
  }

  private static void notNegative(List<InvalidField> invalid, String field, Money amount) {
    if (amount != null && amount.isNegative()) {
      invalid.add(InvalidField.of(field, InvalidField.TOO_SMALL, 0));
    }
  }
}
