package com.devcity.retailos.iam.internal.repository;

import com.devcity.retailos.iam.Permission;
import com.devcity.retailos.iam.internal.model.HeldRole;
import com.devcity.retailos.iam.internal.model.PermissionGrant;
import com.devcity.retailos.iam.internal.model.PinStaff;
import com.devcity.retailos.iam.internal.model.RoleAssignment;
import java.sql.Array;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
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

  /**
   * The roles the user holds that aren't archived, with their names, by name (ADMA-04). Nothing for
   * a user who is turned off or archived.
   */
  public List<HeldRole> heldRoles(UUID userId) {
    return jdbc.sql(
            """
            select ur.user_id, r.id as role_id, r.name as role_name, ur.branch_id
              from user_role ur
              join app_user u on u.tenant_id = ur.tenant_id and u.id = ur.user_id
              join role r on r.tenant_id = ur.tenant_id and r.id = ur.role_id
             where ur.tenant_id = %s
               and ur.user_id = :user
               and u.active and u.archived_at is null
               and r.archived_at is null
             order by r.name, ur.branch_id nulls first
            """
                .formatted(CURRENT_SHOP))
        .param("user", userId)
        .query(HeldRole.class)
        .list();
  }

  /**
   * Every permission the user holds and where, as {@link #branchesWithPermission} finds one
   * (ADMA-04): a branch, or null for every branch.
   */
  public List<PermissionGrant> permissionGrants(UUID userId) {
    return jdbc.sql(
            """
            select distinct rp.permission, ur.branch_id
              from user_role ur
              join app_user u on u.tenant_id = ur.tenant_id and u.id = ur.user_id
              join role r on r.tenant_id = ur.tenant_id and r.id = ur.role_id
              join role_permission rp on rp.tenant_id = ur.tenant_id and rp.role_id = ur.role_id
             where ur.tenant_id = %s
               and ur.user_id = :user
               and u.active and u.archived_at is null
               and r.archived_at is null
            """
                .formatted(CURRENT_SHOP))
        .param("user", userId)
        .query(PermissionGrant.class)
        .list();
  }

  /** The roles the user holds in the current shop, archived roles too, oldest first. */
  public List<RoleAssignment> assignmentsOf(UUID userId) {
    return jdbc.sql(
            """
            select role_id, branch_id
              from user_role
             where tenant_id = %s and user_id = :user
             order by created_at, id
            """
                .formatted(CURRENT_SHOP))
        .param("user", userId)
        .query(RoleAssignment.class)
        .list();
  }

  /**
   * Whether the user is turned on, if they are one of the current shop's and not archived; empty if
   * not.
   */
  public Optional<Boolean> active(UUID userId) {
    return jdbc.sql(
            "select active from app_user where tenant_id = %s and id = :id and archived_at is null"
                .formatted(CURRENT_SHOP))
        .param("id", userId)
        .query(Boolean.class)
        .optional();
  }

  /**
   * Who can sign in with a PIN at the branch (REGA-04): active, not archived, with a PIN set and a
   * role there or for every branch that isn't archived; sorted by name.
   */
  public List<PinStaff> pinStaffAt(UUID branchId) {
    return jdbc.sql(
            """
            select u.id, u.full_name, array_agg(distinct r.name order by r.name) as roles
              from app_user u
              join user_role ur on ur.tenant_id = u.tenant_id and ur.user_id = u.id
              join role r on r.tenant_id = ur.tenant_id and r.id = ur.role_id
             where u.tenant_id = %s
               and u.active and u.archived_at is null and u.pin_hash is not null
               and r.archived_at is null
               and (ur.branch_id is null or ur.branch_id = :branch)
             group by u.id, u.full_name
             order by u.full_name, u.id
            """
                .formatted(CURRENT_SHOP))
        .param("branch", branchId)
        .query((rs, row) -> {
          Array roles = rs.getArray("roles");
          return new PinStaff(
              rs.getObject("id", UUID.class),
              rs.getString("full_name"),
              List.copyOf(Arrays.asList((String[]) roles.getArray())));
        })
        .list();
  }

  /**
   * Whether the user, active and not archived, holds a role that isn't archived in the branch: one
   * given for that branch or for every branch (DEVC-04).
   */
  public boolean holdsRoleIn(UUID userId, UUID branchId) {
    return jdbc.sql(
            """
            select exists (
              select 1
                from user_role ur
                join app_user u on u.tenant_id = ur.tenant_id and u.id = ur.user_id
                join role r on r.tenant_id = ur.tenant_id and r.id = ur.role_id
               where ur.tenant_id = %s
                 and ur.user_id = :user
                 and (ur.branch_id is null or ur.branch_id = :branch)
                 and u.active and u.archived_at is null
                 and r.archived_at is null)
            """
                .formatted(CURRENT_SHOP))
        .param("user", userId)
        .param("branch", branchId)
        .query(Boolean.class)
        .single();
  }

  /** Whether the user is one of the current shop's and not archived. */
  public boolean userExists(UUID userId) {
    return jdbc.sql(
            "select exists (select 1 from app_user where tenant_id = %s and id = :id"
                    .formatted(CURRENT_SHOP)
                + " and archived_at is null)")
        .param("id", userId)
        .query(Boolean.class)
        .single();
  }

  /** Gives the user the role, there; nothing if they already hold it there. */
  public void add(UUID userId, RoleAssignment assignment, UUID by) {
    jdbc.sql(
            """
            insert into user_role (tenant_id, user_id, role_id, branch_id, created_by)
            values (%s, :user, :role, :branch, :by)
            on conflict do nothing
            """
                .formatted(CURRENT_SHOP))
        .param("user", userId)
        .param("role", assignment.roleId())
        .param("branch", assignment.branchId())
        .param("by", by)
        .update();
  }

  /**
   * Takes the role, there, from the user.
   *
   * @return whether they held it
   */
  public boolean remove(UUID userId, RoleAssignment assignment) {
    return jdbc.sql(
                """
                delete from user_role
                 where tenant_id = %s and user_id = :user and role_id = :role
                   and branch_id is not distinct from :branch
                """
                    .formatted(CURRENT_SHOP))
            .param("user", userId)
            .param("role", assignment.roleId())
            .param("branch", assignment.branchId())
            .update()
        > 0;
  }

  /**
   * How many people of the current shop manage users in every branch: active, not archived, with a
   * role that isn't archived granting {@code user.manage} for every branch.
   */
  public int everyBranchUserManagers() {
    return jdbc.sql(
            """
            select count(distinct ur.user_id)
              from user_role ur
              join app_user u on u.tenant_id = ur.tenant_id and u.id = ur.user_id
              join role r on r.tenant_id = ur.tenant_id and r.id = ur.role_id
              join role_permission rp on rp.tenant_id = ur.tenant_id and rp.role_id = ur.role_id
             where ur.tenant_id = %s
               and ur.branch_id is null
               and rp.permission = :permission
               and u.active and u.archived_at is null
               and r.archived_at is null
            """
                .formatted(CURRENT_SHOP))
        .param("permission", Permission.USER_MANAGE.key())
        .query(Integer.class)
        .single();
  }
}
