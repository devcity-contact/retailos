package com.devcity.retailos.iam.internal.repository;

import com.devcity.retailos.iam.RoleLimits;
import com.devcity.retailos.iam.internal.model.StoredRoleLimits;
import com.devcity.retailos.platform.money.Money;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The limits of the shop's roles (AUTZ-05, dd:role_limit). A role without a row has {@link
 * RoleLimits#STRICTEST}: the columns' defaults, read through {@code coalesce}. Each query names the
 * shop the transaction is set to as well as relying on row-level security (TNT-02), so it stays
 * right for a login that bypasses RLS.
 */
@Repository
public class RoleLimitRepository {

  /** The shop the transaction is set to; null, matching nothing, without one. */
  private static final String CURRENT_SHOP =
      "nullif(current_setting('app.tenant_id', true), '')::uuid";

  /** A role's limits, or the strictest without a row ({@code l} left-joined to {@code r}). */
  private static final String LIMITS =
      """
      coalesce(l.discount_max_pct, 0) as discount_max_pct,
      case when l.role_id is null then 0 else l.discount_max_amount end as discount_max_amount,
      coalesce(l.discount_above, 'PIN') as discount_above,
      case when l.role_id is null then 0 else l.refund_max_amount end as refund_max_amount,
      case when l.role_id is null then 0 else l.adjust_max_value end as adjust_max_value
      """;

  private final JdbcClient jdbc;

  public RoleLimitRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** Every role of the shop that isn't archived, with its limits: built-in first, then by name. */
  public List<StoredRoleLimits> all() {
    return jdbc.sql(
            """
            select r.id, r.name, r.builtin, coalesce(l.version, 0) as version, %s
              from role r
              left join role_limit l on l.tenant_id = r.tenant_id and l.role_id = r.id
             where r.tenant_id = %s and r.archived_at is null
             order by r.builtin desc, lower(r.name), r.name
            """
                .formatted(LIMITS, CURRENT_SHOP))
        .query(RoleLimitRepository::stored)
        .list();
  }

  /** One role's limits, if it is the shop's and not archived. */
  public Optional<StoredRoleLimits> of(UUID roleId) {
    return jdbc.sql(
            """
            select r.id, r.name, r.builtin, coalesce(l.version, 0) as version, %s
              from role r
              left join role_limit l on l.tenant_id = r.tenant_id and l.role_id = r.id
             where r.tenant_id = %s and r.id = :role and r.archived_at is null
            """
                .formatted(LIMITS, CURRENT_SHOP))
        .param("role", roleId)
        .query(RoleLimitRepository::stored)
        .optional();
  }

  /**
   * Sets a role's limits if they are still at the version the caller read: the first change of a
   * role without a row (version 0) adds it at version 1.
   *
   * @return false if they changed meanwhile, and nothing changed
   */
  public boolean save(UUID roleId, long expectedVersion, RoleLimits limits, UUID by) {
    return jdbc.sql(
                """
                insert into role_limit (tenant_id, role_id, discount_max_pct, discount_max_amount,
                                        discount_above, refund_max_amount, adjust_max_value,
                                        created_by, version)
                select %1$s, cast(:role as uuid), cast(:pct as numeric),
                       cast(:discount as numeric), cast(:above as text), cast(:refund as numeric),
                       cast(:adjust as numeric), cast(:by as uuid), 1
                 where cast(:version as bigint) = 0
                    or exists (select 1 from role_limit
                                where tenant_id = %1$s and role_id = cast(:role as uuid))
                on conflict (tenant_id, role_id) do update
                   set discount_max_pct = excluded.discount_max_pct,
                       discount_max_amount = excluded.discount_max_amount,
                       discount_above = excluded.discount_above,
                       refund_max_amount = excluded.refund_max_amount,
                       adjust_max_value = excluded.adjust_max_value,
                       updated_at = now(), updated_by = cast(:by as uuid),
                       version = role_limit.version + 1
                 where role_limit.version = cast(:version as bigint)
                """
                    .formatted(CURRENT_SHOP))
            .param("role", roleId)
            .param("pct", limits.discountMaxPct())
            .param("discount", amount(limits.discountMaxAmount()))
            .param("above", limits.discountAbove().name())
            .param("refund", amount(limits.refundMaxAmount()))
            .param("adjust", amount(limits.adjustMaxValue()))
            .param("by", by)
            .param("version", expectedVersion)
            .update()
        > 0;
  }

  /**
   * The limits of each role the user holds in the branch, through a role for every branch or for
   * this one: only for an active user who isn't archived, and roles that aren't archived.
   */
  public List<RoleLimits> heldIn(UUID userId, UUID branchId) {
    return jdbc.sql(
            """
            select %s
              from user_role ur
              join app_user u on u.tenant_id = ur.tenant_id and u.id = ur.user_id
              join role r on r.tenant_id = ur.tenant_id and r.id = ur.role_id
              left join role_limit l on l.tenant_id = r.tenant_id and l.role_id = r.id
             where ur.tenant_id = %s
               and ur.user_id = :user
               and (ur.branch_id is null or ur.branch_id = :branch)
               and u.active and u.archived_at is null
               and r.archived_at is null
            """
                .formatted(LIMITS, CURRENT_SHOP))
        .param("user", userId)
        .param("branch", branchId)
        .query((rs, n) -> limits(rs))
        .list();
  }

  private static StoredRoleLimits stored(ResultSet rs, int row) throws SQLException {
    return new StoredRoleLimits(
        rs.getObject("id", UUID.class),
        rs.getString("name"),
        rs.getBoolean("builtin"),
        limits(rs),
        rs.getLong("version"));
  }

  private static RoleLimits limits(ResultSet rs) throws SQLException {
    return new RoleLimits(
        rs.getBigDecimal("discount_max_pct"),
        money(rs.getBigDecimal("discount_max_amount")),
        RoleLimits.Above.valueOf(rs.getString("discount_above")),
        money(rs.getBigDecimal("refund_max_amount")),
        money(rs.getBigDecimal("adjust_max_value")));
  }

  private static Money money(BigDecimal amount) {
    return amount == null ? null : Money.of(amount);
  }

  private static BigDecimal amount(Money money) {
    return money == null ? null : money.amount();
  }
}
