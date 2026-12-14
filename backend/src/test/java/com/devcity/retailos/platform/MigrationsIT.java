package com.devcity.retailos.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devcity.retailos.IntegrationTest;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationState;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * DB-01: Flyway migrates an empty PostgreSQL 18 when the application starts, every script applies,
 * the platform tables have the shapes Spring Modulith and ShedLock expect, and clean is refused
 * outside the local profile.
 */
class MigrationsIT extends IntegrationTest {

  @Autowired Flyway flyway;

  /**
   * The 56 tables of ../Doc/data-dictionary.html, in the order of the database build order (DB-04
   * to DB-07). A table added to the dictionary is added here in the same change.
   */
  static final List<String> DATA_DICTIONARY =
      List.of(
          // 1 Store & staff
          "tenant",
          "tenant_module",
          "branch",
          "register",
          "app_user",
          "role",
          "role_permission",
          "user_role",
          "refresh_token",
          "device",
          "device_enrollment",
          "device_heartbeat",
          "audit_log",
          "cash_session",
          "cash_movement",
          "cash_count",
          "sync_change_log",
          "sync_cursor",
          "sync_inbox",
          "catalog_snapshot",
          // 2 Catalog
          "brand",
          "category",
          "tax_rate",
          "unit",
          "product",
          "sku",
          "unit_conversion",
          "barcode",
          "price_list",
          "price_list_item",
          "discount_rule",
          // 3 Inventory
          "supplier",
          "stock_location",
          "batch",
          "goods_receipt",
          "goods_receipt_line",
          "stock_movement",
          "stock_balance",
          "stock_exception",
          "stock_count",
          "stock_count_line",
          // 4 Sales
          "customer",
          "credit_account",
          "tender_type",
          "sale",
          "receipt_registry",
          "sale_line",
          "sale_line_allocation",
          "payment",
          "sale_return",
          "sale_return_line",
          "refund_payment",
          "held_bill",
          "credit_ledger",
          "tax_document",
          "fiscal_submission");

  /**
   * TEST-03: on the empty database this run started with, the migrations made every table of the
   * data dictionary, each with row-level security enabled and forced (INV-01).
   */
  @Test
  void everyDataDictionaryTableExistsWithRowSecurityForced() {
    List<String> forced =
        jdbc.sql(
                "select c.relname from pg_class c join pg_namespace n on n.oid = c.relnamespace"
                    + " where n.nspname = 'public' and c.relname in (:names)"
                    + " and c.relrowsecurity and c.relforcerowsecurity")
            .param("names", DATA_DICTIONARY)
            .query(String.class)
            .list();

    assertThat(DATA_DICTIONARY).hasSize(56).doesNotHaveDuplicates();
    assertThat(forced).containsExactlyInAnyOrderElementsOf(DATA_DICTIONARY);
  }

  @Test
  void everyMigrationIsAppliedAndNoneIsPending() {
    MigrationInfo[] all = flyway.info().all();

    assertThat(all).isNotEmpty();
    assertThat(all)
        .allSatisfy(info -> assertThat(info.getState()).isEqualTo(MigrationState.SUCCESS));
    assertThat(flyway.info().pending()).isEmpty();
    assertThat(all[0].getVersion().getVersion()).isEqualTo("0.1");
  }

  @Test
  void theAppliedScriptsStillMatchTheirChecksums() {
    assertThat(flyway.validateWithResult().validationSuccessful).isTrue();
  }

  @Test
  void createsTheOutboxTableSpringModulithExpects() {
    assertThat(columns("event_publication"))
        .containsExactly(
            "id",
            "listener_id",
            "event_type",
            "serialized_event",
            "publication_date",
            "completion_date",
            "status",
            "completion_attempts",
            "last_resubmission_date");
  }

  @Test
  void createsTheLockTableShedLockExpects() {
    assertThat(columns("shedlock")).containsExactly("name", "lock_until", "locked_at", "locked_by");
  }

  @Test
  void refusesToCleanOutsideTheLocalProfile() {
    assertThatThrownBy(flyway::clean)
        .isInstanceOf(FlywayException.class)
        .hasMessageContaining("cleanDisabled");
    assertThat(columns("event_publication")).isNotEmpty();
  }

  List<String> columns(String table) {
    return jdbc.sql(
            "select column_name from information_schema.columns where table_name = :table"
                + " order by ordinal_position")
        .param("table", table)
        .query(String.class)
        .list();
  }
}
