package com.devcity.retailos.iam.internal.repository;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The roles a person holds in the current shop, and where (dd:user_role, dd:role_permission). Each
 * query names the shop the transaction is set to as well as relying on row-level security (TNT-02),
 * so it stays right for a login that bypasses RLS.
 */
@Repository
public class UserRoleRepository {

  /** The shop the transaction is set to; null, matching nothing, without one. */
  private static final String CURRENT_SHOP =
      "nullif(current_setting('app.tenant_id', true), '')::uuid";

  private final JdbcClient jdbc;

  public UserRoleRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Where the user holds the permission: one entry per role that grants it, the role's branch, or
   * {@code null} for a role given for every branch. Only a user who is active and not archived, and
   * roles that aren't archived, count.
   */
  public List<UUID> branchesWithPermission(UUID userId, String permission) {
    return jdbc.sql(
            """
            select ur.branch_id
              from user_role ur
              join app_user u on u.tenant_id = ur.tenant_id and u.id = ur.user_id
              join role r on r.tenant_id = ur.tenant_id and r.id = ur.role_id
              join role_permission rp on rp.tenant_id = ur.tenant_id and rp.role_id = ur.role_id
             where ur.tenant_id = %s
               and ur.user_id = :user
               and rp.permission = :permission
               and u.active and u.archived_at is null
               and r.archived_at is null
            """
                .formatted(CURRENT_SHOP))
        .param("user", userId)
        .param("permission", permission)
        .query(UUID.class)
        .list();
  }
}
