package com.devcity.retailos.iam.internal.repository;

import com.devcity.retailos.iam.BranchScope;
import com.devcity.retailos.iam.internal.model.HeldRole;
import com.devcity.retailos.iam.internal.model.UserAccount;
import com.devcity.retailos.iam.internal.model.UserFilter;
import com.devcity.retailos.platform.paging.PageQuery;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The shop's people for the users API (AUTZ-07, dd:app_user); archived people are left out. Each
 * query names the shop the transaction is set to as well as relying on row-level security (TNT-02),
 * so it stays right for a login that bypasses RLS.
 */
@Repository
public class UserRepository {

  /** The shop the transaction is set to; null, matching nothing, without one. */
  private static final String CURRENT_SHOP =
      "nullif(current_setting('app.tenant_id', true), '')::uuid";

  private static final String COLUMNS =
      """
      u.id, u.full_name, u.email, u.active,
      (u.email is not null and u.password_hash is null) as invited,
      u.mfa_enabled, u.version
      """;

  private static final String INVITED = "(u.email is not null and u.password_hash is null)";

  private final JdbcClient jdbc;

  public UserRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * One page of the shop's people.
   *
   * @param visibleTo the branches the asker manages users in: only people with a role in one of
   *     them, unless they manage every branch
   */
  public List<UserAccount> page(
      UserFilter filter, BranchScope visibleTo, PageQuery<UserAccount> page) {
    StringBuilder sql =
        new StringBuilder("select ")
            .append(COLUMNS)
            .append(" from app_user u where u.tenant_id = ")
            .append(CURRENT_SHOP)
            .append(" and u.archived_at is null");
    Map<String, Object> params = new HashMap<>();
    if (!visibleTo.allBranches()) {
      sql.append(
          " and exists (select 1 from user_role v where v.tenant_id = u.tenant_id"
              + " and v.user_id = u.id and v.branch_id in (:visible))");
      params.put(
          "visible",
          visibleTo.branches().isEmpty()
              ? List.of(new UUID(0, 0))
              : List.copyOf(visibleTo.branches()));
    }
    if (filter.branchId() != null) {
      sql.append(
          " and exists (select 1 from user_role b where b.tenant_id = u.tenant_id"
              + " and b.user_id = u.id and (b.branch_id = :branch or b.branch_id is null))");
      params.put("branch", filter.branchId());
    }
    if (filter.status() != null) {
      sql.append(
          switch (filter.status()) {
            case DEACTIVATED -> " and not u.active";
            case INVITED -> " and u.active and " + INVITED;
            case ACTIVE -> " and u.active and not " + INVITED;
          });
    }
    if (filter.text() != null && !filter.text().isBlank()) {
      sql.append(
          " and (u.full_name ilike :text escape '\\' or coalesce(u.email, '') ilike :text escape"
              + " '\\')");
      params.put("text", "%" + likeEscaped(filter.text().strip()) + "%");
    }
    sql.append(" and ")
        .append(page.afterCondition())
        .append(" order by ")
        .append(page.orderBy())
        .append(" limit :limit");
    return jdbc.sql(sql.toString())
        .params(params)
        .params(page.afterParams())
        .param("limit", page.fetchSize())
        .query(UserAccount.class)
        .list();
  }

  /** The person, if they are the shop's and not archived. */
  public Optional<UserAccount> find(UUID id) {
    return jdbc.sql(
            "select %s from app_user u where u.tenant_id = %s and u.id = :id and u.archived_at is null"
                .formatted(COLUMNS, CURRENT_SHOP))
        .param("id", id)
        .query(UserAccount.class)
        .optional();
  }

  /** The roles each of these people holds, with the roles' names; archived roles too. */
  public Map<UUID, List<HeldRole>> heldRoles(Collection<UUID> userIds) {
    Map<UUID, List<HeldRole>> held = new HashMap<>();
    if (userIds.isEmpty()) {
      return held;
    }
    jdbc.sql(
            """
            select ur.user_id, ur.role_id, r.name as role_name, ur.branch_id
              from user_role ur
              join role r on r.tenant_id = ur.tenant_id and r.id = ur.role_id
             where ur.tenant_id = %s and ur.user_id in (:users)
             order by ur.created_at, ur.id
            """
                .formatted(CURRENT_SHOP))
        .param("users", List.copyOf(userIds))
        .query(HeldRole.class)
        .list()
        .forEach(role -> held.computeIfAbsent(role.userId(), id -> new ArrayList<>()).add(role));
    return held;
  }

  /** How many of the current shop's people have their accounts on (BIZ-06's user limit). */
  public long activeCount() {
    return jdbc.sql(
            "select count(*) from app_user where tenant_id = %s and active and archived_at is null"
                .formatted(CURRENT_SHOP))
        .query(Long.class)
        .single();
  }

  /** A new person of the current shop; their id. */
  public UUID create(String fullName, String email, UUID by) {
    return jdbc.sql(
            """
            insert into app_user (tenant_id, full_name, email, created_by)
            values (%s, :name, :email, :by)
            returning id
            """
                .formatted(CURRENT_SHOP))
        .param("name", fullName)
        .param("email", email)
        .param("by", by)
        .query(UUID.class)
        .single();
  }

  /**
   * A new shop's owner (BIZ-01), with their password, who can't sign in until they confirm their
   * e-mail address; their id.
   *
   * @throws org.springframework.dao.DuplicateKeyException another account, in any shop, has the
   *     e-mail address (V7)
   */
  public UUID createOwner(String fullName, String email, String passwordHash) {
    return jdbc.sql(
            """
            insert into app_user (tenant_id, full_name, email, password_hash, email_unverified)
            values (%s, :name, :email, :hash, true)
            returning id
            """
                .formatted(CURRENT_SHOP))
        .param("name", fullName)
        .param("email", email)
        .param("hash", passwordHash)
        .query(UUID.class)
        .single();
  }

  /**
   * Renames the person if they are still at the version the caller read.
   *
   * @return false if they changed meanwhile, or aren't the shop's
   */
  public boolean rename(UUID id, long expectedVersion, String fullName, UUID by) {
    return jdbc.sql(
                """
                update app_user
                   set full_name = :name, version = version + 1, updated_at = now(), updated_by = :by
                 where tenant_id = %s and id = :id and version = :version and archived_at is null
                """
                    .formatted(CURRENT_SHOP))
            .param("name", fullName)
            .param("by", by)
            .param("id", id)
            .param("version", expectedVersion)
            .update()
        > 0;
  }

  /**
   * Turns the person off. Their token version rises with it (V9's trigger), so every token they
   * hold stops working.
   *
   * @return false if they were off already, or aren't the shop's
   */
  public boolean deactivate(UUID id, UUID by) {
    return jdbc.sql(
                """
                update app_user
                   set active = false, version = version + 1, updated_at = now(), updated_by = :by
                 where tenant_id = %s and id = :id and active and archived_at is null
                """
                    .formatted(CURRENT_SHOP))
            .param("by", by)
            .param("id", id)
            .update()
        > 0;
  }

  /** {@code %}, {@code _} and {@code \} as themselves in an {@code ilike} pattern. */
  static String likeEscaped(String text) {
    return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
  }
}
