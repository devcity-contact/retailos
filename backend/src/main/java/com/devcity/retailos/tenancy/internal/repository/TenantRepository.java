package com.devcity.retailos.tenancy.internal.repository;

import com.devcity.retailos.tenancy.RegisterSummary;
import com.devcity.retailos.tenancy.internal.model.BusinessProfile;
import com.devcity.retailos.tenancy.internal.model.PlanState;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The current shop's row in {@code tenant} and its {@code tenant_module} rows: the shop the
 * transaction is set to (TNT-02). Each query names it as well as relying on row-level security, so
 * it stays right for a login that bypasses RLS (the database owner, in tests and maintenance);
 * without a shop both find nothing.
 */
@Repository
public class TenantRepository {

  /** The shop the transaction is set to; null, matching nothing, without one. */
  private static final String CURRENT_SHOP =
      "nullif(current_setting('app.tenant_id', true), '')::uuid";

  private final JdbcClient jdbc;

  public TenantRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Creates the shop the transaction is set to (BIZ-01): its id is the one in {@code
   * app.tenant_id}, so a transaction can only ever create its own shop, and row-level security
   * checks it again. A new shop is on trial until {@code trialEnd} (BIZ-07), on the Lite plan.
   */
  public void create(String name, LocalDate trialEnd) {
    jdbc.sql(
            "insert into tenant (id, name, paid_until) values ("
                + CURRENT_SHOP
                + ", :name, :trialEnd)")
        .param("name", name)
        .param("trialEnd", trialEnd)
        .update();
  }

  /**
   * Gives the current shop its reference data (DB-11): the six built-in roles with their
   * permissions, payment types, common units and VAT rates.
   */
  public void seedReferenceData() {
    jdbc.sql("select seed_tenant_reference_data(" + CURRENT_SHOP + ")").query().listOfRows();
  }

  /**
   * The current shop's plan (BIZ-06); empty without a shop.
   *
   * @param hold whether to hold the shop's row until the transaction ends, so two transactions
   *     checking a limit at the same moment take turns. It takes the weaker lock that still lets
   *     other rows refer to the shop, so sales and the rest carry on.
   */
  public Optional<PlanState> planState(boolean hold) {
    return jdbc.sql(
            """
            select plan, status, paid_until, extra_registers
              from tenant
             where id = %s
            """
                    .formatted(CURRENT_SHOP)
                + (hold ? " for no key update" : ""))
        .query(PlanState.class)
        .optional();
  }

  /** The current shop's business details; empty without a shop. */
  public Optional<BusinessProfile> profile() {
    return jdbc.sql(
            """
            select id, name, address, phone, vat_number, timezone as time_zone, status, plan, version
              from tenant
             where id = %s
            """
                .formatted(CURRENT_SHOP))
        .query(BusinessProfile.class)
        .optional();
  }

  /**
   * Changes the current shop's business details if they are still at the version the caller read.
   *
   * @return false if they changed meanwhile
   */
  public boolean changeProfile(
      long version, String name, String address, String phone, String vatNumber, UUID by) {
    return jdbc.sql(
                """
                update tenant
                   set name = :name, address = :address, phone = :phone, vat_number = :vat,
                       version = version + 1, updated_at = now(), updated_by = :by
                 where id = %s and version = :version
                """
                    .formatted(CURRENT_SHOP))
            .param("name", name)
            .param("address", address)
            .param("phone", phone)
            .param("vat", vatNumber)
            .param("by", by)
            .param("version", version)
            .update()
        > 0;
  }

  /** The current shop's name; empty without a shop. */
  public Optional<String> name() {
    return jdbc.sql("select name from tenant where id = " + CURRENT_SHOP)
        .query(String.class)
        .optional();
  }

  /** The current shop's status, as stored; empty without a shop. */
  public Optional<String> status() {
    return jdbc.sql("select status from tenant where id = " + CURRENT_SHOP)
        .query(String.class)
        .optional();
  }

  /** The current shop's time zone, e.g. {@code Asia/Colombo}; empty without a shop. */
  public Optional<String> timeZone() {
    return jdbc.sql("select timezone from tenant where id = " + CURRENT_SHOP)
        .query(String.class)
        .optional();
  }

  /**
   * Moves the current shop to another status (BIZ-07), if it still has {@code from}.
   *
   * @return false if its status changed meanwhile
   */
  public boolean changeStatus(String from, String to) {
    return jdbc.sql(
                """
                update tenant
                   set status = :to, version = version + 1, updated_at = now(), updated_by = null
                 where id = %s and status = :from
                """
                    .formatted(CURRENT_SHOP))
            .param("from", from)
            .param("to", to)
            .update()
        > 0;
  }

  /** One of the current shop's registers, with its branch's code, if it is active. */
  public Optional<RegisterSummary> activeRegister(UUID registerId) {
    return jdbc.sql(
            """
            select r.id, r.code, r.name, r.branch_id, b.code as branch_code, r.last_receipt_seq
              from register r
              join branch b on b.tenant_id = r.tenant_id and b.id = r.branch_id
             where r.tenant_id = %s and r.id = :id and r.archived_at is null
            """
                .formatted(CURRENT_SHOP))
        .param("id", registerId)
        .query(RegisterSummary.class)
        .optional();
  }

  /** The current shop's active registers, with their branches' codes. */
  public java.util.List<RegisterSummary> activeRegisters() {
    return jdbc.sql(
            """
            select r.id, r.code, r.name, r.branch_id, b.code as branch_code, r.last_receipt_seq
              from register r
              join branch b on b.tenant_id = r.tenant_id and b.id = r.branch_id
             where r.tenant_id = %s and r.archived_at is null
             order by b.code, r.code
            """
                .formatted(CURRENT_SHOP))
        .query(RegisterSummary.class)
        .list();
  }

  /** The branch of the current shop's register, if it is active. */
  public Optional<UUID> activeRegisterBranch(UUID registerId) {
    return jdbc.sql(
            "select branch_id from register where tenant_id = "
                + CURRENT_SHOP
                + " and id = :id and archived_at is null")
        .param("id", registerId)
        .query(UUID.class)
        .optional();
  }

  /** Whether the branch is the current shop's and not archived. */
  public boolean branchOpen(UUID branchId) {
    return jdbc.sql(
            "select exists (select 1 from branch where tenant_id = "
                + CURRENT_SHOP
                + " and id = :id and archived_at is null)")
        .param("id", branchId)
        .query(Boolean.class)
        .single();
  }

  /**
   * Every shop a scheduled job runs for: those that aren't suspended, in a stable order. Read
   * through {@code active_tenant_ids()} (V13), the one query here that sees past the current shop.
   */
  public List<UUID> activeIds() {
    return jdbc.sql("select id from active_tenant_ids() as id").query(UUID.class).list();
  }

  /**
   * Switches a module on or off for the current shop (BIZ-05).
   *
   * @return whether that changed it: {@code false} if it already was, e.g. after someone else
   *     switched it at the same moment
   */
  public boolean switchModule(String moduleKey, boolean enabled, UUID by) {
    return jdbc.sql(
                """
                insert into tenant_module (tenant_id, module_key, enabled, created_by)
                values (%s, :key, :enabled, :by)
                on conflict (tenant_id, module_key) do update
                   set enabled = excluded.enabled, version = tenant_module.version + 1,
                       updated_at = now(), updated_by = :by
                 where tenant_module.enabled <> excluded.enabled
                """
                    .formatted(CURRENT_SHOP))
            .param("key", moduleKey)
            .param("enabled", enabled)
            .param("by", by)
            .update()
        == 1;
  }

  /** The keys of the current shop's switched-on modules, in order. */
  public List<String> enabledModules() {
    return jdbc.sql(
            "select module_key from tenant_module where tenant_id = "
                + CURRENT_SHOP
                + " and enabled order by module_key")
        .query(String.class)
        .list();
  }
}
