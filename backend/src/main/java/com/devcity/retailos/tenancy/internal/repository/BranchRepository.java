package com.devcity.retailos.tenancy.internal.repository;

import com.devcity.retailos.tenancy.internal.model.Branch;
import com.devcity.retailos.tenancy.internal.model.Register;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The shop's branches and their registers (DEVC-01, dd:branch, dd:register). Archived branches are
 * left out; archived registers are listed as inactive. Each query names the shop the transaction is
 * set to as well as relying on row-level security (TNT-02), so it stays right for a login that
 * bypasses RLS.
 */
@Repository
public class BranchRepository {

  /** The shop the transaction is set to; null, matching nothing, without one. */
  private static final String CURRENT_SHOP =
      "nullif(current_setting('app.tenant_id', true), '')::uuid";

  private static final String BRANCH =
      """
      select b.id, b.code, b.name, b.address, b.phone, t.timezone as time_zone, b.version
        from branch b
        join tenant t on t.id = b.tenant_id
      """;

  private static final String REGISTER =
      """
      select r.id, r.branch_id, r.code, r.name, r.archived_at is null as active, r.version
        from register r
      """;

  private final JdbcClient jdbc;

  public BranchRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** Every branch of the shop that isn't archived, by code. */
  public List<Branch> branches() {
    return jdbc.sql(
            BRANCH
                + " where b.tenant_id = %s and b.archived_at is null order by b.code"
                    .formatted(CURRENT_SHOP))
        .query(Branch.class)
        .list();
  }

  /** The branch, if it is the shop's and not archived. */
  public Optional<Branch> branch(UUID id) {
    return jdbc.sql(
            BRANCH
                + " where b.tenant_id = %s and b.id = :id and b.archived_at is null"
                    .formatted(CURRENT_SHOP))
        .param("id", id)
        .query(Branch.class)
        .optional();
  }

  /** A new branch of the current shop; its id. */
  public UUID createBranch(String code, String name, String address, String phone, UUID by) {
    return jdbc.sql(
            """
            insert into branch (tenant_id, code, name, address, phone, created_by)
            values (%s, :code, :name, :address, :phone, :by)
            returning id
            """
                .formatted(CURRENT_SHOP))
        .param("code", code)
        .param("name", name)
        .param("address", address)
        .param("phone", phone)
        .param("by", by)
        .query(UUID.class)
        .single();
  }

  /**
   * Changes a branch's name, address and phone if it is still at the version the caller read; its
   * code never changes.
   *
   * @return false if it changed meanwhile, or isn't the shop's
   */
  public boolean changeBranch(
      UUID id, long version, String name, String address, String phone, UUID by) {
    return jdbc.sql(
                """
                update branch
                   set name = :name, address = :address, phone = :phone,
                       version = version + 1, updated_at = now(), updated_by = :by
                 where tenant_id = %s and id = :id and version = :version
                   and archived_at is null
                """
                    .formatted(CURRENT_SHOP))
            .param("name", name)
            .param("address", address)
            .param("phone", phone)
            .param("by", by)
            .param("id", id)
            .param("version", version)
            .update()
        > 0;
  }

  /** How many branches the shop has that aren't archived (BIZ-06). */
  public int openBranches() {
    return jdbc.sql(
            "select count(*) from branch where tenant_id = %s and archived_at is null"
                .formatted(CURRENT_SHOP))
        .query(Integer.class)
        .single();
  }

  /**
   * How many active registers each of the shop's branches has (BIZ-06); none for a branch without.
   */
  public Map<UUID, Integer> activeRegistersByBranch() {
    return jdbc
        .sql(
            """
            select r.branch_id, count(*) as registers
              from register r
              join branch b on b.id = r.branch_id and b.archived_at is null
             where r.tenant_id = %s and r.archived_at is null
             group by r.branch_id
            """
                .formatted(CURRENT_SHOP))
        .query(
            (row, n) -> Map.entry(row.getObject("branch_id", UUID.class), row.getInt("registers")))
        .list()
        .stream()
        .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
  }

  /** The branch's registers, active or not, by code. */
  public List<Register> registers(UUID branchId) {
    return jdbc.sql(
            REGISTER
                + " where r.tenant_id = %s and r.branch_id = :branch order by r.code"
                    .formatted(CURRENT_SHOP))
        .param("branch", branchId)
        .query(Register.class)
        .list();
  }

  /** The register, if it is the shop's. */
  public Optional<Register> register(UUID id) {
    return jdbc.sql(REGISTER + " where r.tenant_id = %s and r.id = :id".formatted(CURRENT_SHOP))
        .param("id", id)
        .query(Register.class)
        .optional();
  }

  /** A new register of one of the current shop's branches; its id. */
  public UUID createRegister(UUID branchId, String code, String name, UUID by) {
    return jdbc.sql(
            """
            insert into register (tenant_id, branch_id, code, name, created_by)
            values (%s, :branch, :code, :name, :by)
            returning id
            """
                .formatted(CURRENT_SHOP))
        .param("branch", branchId)
        .param("code", code)
        .param("name", name)
        .param("by", by)
        .query(UUID.class)
        .single();
  }

  /**
   * Renames a register and turns it on or off, if it is still at the version the caller read.
   *
   * @return false if it changed meanwhile, or isn't the shop's
   */
  public boolean changeRegister(UUID id, long version, String name, boolean active, UUID by) {
    return jdbc.sql(
                """
                update register
                   set name = :name,
                       archived_at = case when :active then null
                                          else coalesce(archived_at, now()) end,
                       version = version + 1, updated_at = now(), updated_by = :by
                 where tenant_id = %s and id = :id and version = :version
                """
                    .formatted(CURRENT_SHOP))
            .param("name", name)
            .param("active", active)
            .param("by", by)
            .param("id", id)
            .param("version", version)
            .update()
        > 0;
  }
}
