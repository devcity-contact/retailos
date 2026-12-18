package com.devcity.retailos.iam.internal.repository;

import com.devcity.retailos.iam.Permission;
import com.devcity.retailos.iam.internal.model.Role;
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
 * The shop's roles and what each grants (AUTZ-02, dd:role, dd:role_permission). Archived roles are
 * left out. Each query names the shop the transaction is set to as well as relying on row-level
 * security (TNT-02), so it stays right for a login that bypasses RLS.
 *
 * <p>Changing what a role grants raises the token version of everyone with it, in the database
 * (V9's {@code role_permission_changed}), so their next request picks the change up (AUTN-12).
 */
@Repository
public class RoleRepository {

  /** The shop the transaction is set to; null, matching nothing, without one. */
  private static final String CURRENT_SHOP =
      "nullif(current_setting('app.tenant_id', true), '')::uuid";

  private final JdbcClient jdbc;

  public RoleRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  private record Row(UUID id, String name, boolean builtin, long version) {}

  private record Grant(UUID roleId, String permission) {}

  /** Every role of the shop that isn't archived: built-in first, then by name. */
  public List<Role> all() {
    List<Row> rows =
        jdbc.sql(
                """
                select id, name, builtin, version
                  from role
                 where tenant_id = %s and archived_at is null
                 order by builtin desc, lower(name), name
                """
                    .formatted(CURRENT_SHOP))
            .query(Row.class)
            .list();
    Map<UUID, List<Permission>> grants = new HashMap<>();
    jdbc.sql(
            """
            select rp.role_id, rp.permission
              from role_permission rp
              join role r on r.tenant_id = rp.tenant_id and r.id = rp.role_id
             where rp.tenant_id = %s and r.archived_at is null
            """
                .formatted(CURRENT_SHOP))
        .query(Grant.class)
        .list()
        .forEach(grant ->
            Permission.of(grant.permission())
                .ifPresent(permission ->
                    grants
                        .computeIfAbsent(grant.roleId(), id -> new ArrayList<>())
                        .add(permission)));
    return rows.stream()
        .map(row ->
            new Role(
                row.id(),
                row.name(),
                row.builtin(),
                grants.getOrDefault(row.id(), List.of()),
                row.version()))
        .toList();
  }

  /** The role, if it is the shop's and not archived. */
  public Optional<Role> find(UUID id) {
    return jdbc.sql(
            """
            select id, name, builtin, version
              from role
             where tenant_id = %s and id = :id and archived_at is null
            """
                .formatted(CURRENT_SHOP))
        .param("id", id)
        .query(Row.class)
        .optional()
        .map(row ->
            new Role(row.id(), row.name(), row.builtin(), permissionsOf(row.id()), row.version()));
  }

  /** The shop's built-in role with this name, such as {@code Owner}, as sign-up seeds it. */
  public Optional<UUID> builtIn(String name) {
    return jdbc.sql(
            """
            select id from role
             where tenant_id = %s and builtin and name = :name and archived_at is null
            """
                .formatted(CURRENT_SHOP))
        .param("name", name)
        .query(UUID.class)
        .optional();
  }

  private List<Permission> permissionsOf(UUID roleId) {
    return jdbc
        .sql(
            "select permission from role_permission where tenant_id = %s and role_id = :role"
                .formatted(CURRENT_SHOP))
        .param("role", roleId)
        .query(String.class)
        .list()
        .stream()
        .flatMap(key -> Permission.of(key).stream())
        .toList();
  }

  /**
   * Whether another role of the shop, archived ones too, has the name, ignoring case: two roles
   * called {@code Cashier} and {@code cashier} would be told apart by nobody.
   *
   * @param except the role being renamed, or {@code null}
   */
  public boolean nameTaken(String name, UUID except) {
    return jdbc.sql(
            """
            select exists (
              select 1 from role
               where tenant_id = %s and lower(name) = lower(:name)
                 and id is distinct from :except)
            """
                .formatted(CURRENT_SHOP))
        .param("name", name)
        .param("except", except)
        .query(Boolean.class)
        .single();
  }

  /** A new custom role in the current shop; its id. */
  public UUID create(String name, Collection<Permission> permissions, UUID createdBy) {
    UUID id =
        jdbc.sql(
                """
                insert into role (tenant_id, name, builtin, created_by)
                values (%s, :name, false, :by)
                returning id
                """
                    .formatted(CURRENT_SHOP))
            .param("name", name)
            .param("by", createdBy)
            .query(UUID.class)
            .single();
    grant(id, permissions, createdBy);
    return id;
  }

  /**
   * Renames a custom role and makes it grant exactly these permissions, if it is still at the
   * version the caller read: removed grants are deleted and new ones added, so the ones kept are
   * untouched.
   *
   * @return false if no such custom role is at that version, and nothing changed
   */
  public boolean change(
      UUID id, long expectedVersion, String name, Collection<Permission> permissions, UUID by) {
    int changed =
        jdbc.sql(
                """
                update role
                   set name = :name, version = version + 1, updated_at = now(), updated_by = :by
                 where tenant_id = %s and id = :id and version = :version
                   and not builtin and archived_at is null
                """
                    .formatted(CURRENT_SHOP))
            .param("name", name)
            .param("by", by)
            .param("id", id)
            .param("version", expectedVersion)
            .update();
    if (changed == 0) {
      return false;
    }
    jdbc.sql(
            """
            delete from role_permission
             where tenant_id = %s and role_id = :role and permission not in (:keys)
            """
                .formatted(CURRENT_SHOP))
        .param("role", id)
        .param("keys", permissions.stream().map(Permission::key).toList())
        .update();
    grant(id, permissions, by);
    return true;
  }

  private void grant(UUID roleId, Collection<Permission> permissions, UUID by) {
    for (Permission permission : permissions) {
      jdbc.sql(
              """
              insert into role_permission (tenant_id, role_id, permission, created_by)
              values (%s, :role, :permission, :by)
              on conflict do nothing
              """
                  .formatted(CURRENT_SHOP))
          .param("role", roleId)
          .param("permission", permission.key())
          .param("by", by)
          .update();
    }
  }
}
