package com.devcity.retailos.platform;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * DB-03: every table the migrations create follows the SQL conventions ({@link SchemaConventions},
 * ../Doc/data-model.html#conventions), and each convention is proved to fail on a deliberately bad
 * table in a fixture schema, so a check that never fails can't pass for one that works.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Testcontainers
class SchemaConventionsIT {

  @Container @ServiceConnection
  static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

  static final String FIXTURE = "conventions_fixture";

  /** Rule -> what its failure message must name in the fixture schema. */
  static final Map<String, String> EXPECTED =
      Map.of(
          "uuid-v7-ids", "serial_key.id: the primary key is integer, not uuid",
          "utc-times", "local_time.opened_at: is timestamp without time zone, not timestamptz",
          "exact-decimals", "float_price.discount: is double precision",
          "money-and-quantity-scale", "short_money.unit_price: money is numeric(19,4)",
          "audit-columns", "no_version.version: a table with updated_at needs version",
          "snake-case-names", "camel_case.heldBy: not snake_case",
          "text-enums", "sale_status: an enum type",
          "row-level-security", "no_rls: row-level security isn't enabled");

  @Autowired JdbcClient jdbc;

  /** Two good tables (a row and an ordered log), then one bad table per rule. */
  @BeforeAll
  static void createFixture(@Autowired JdbcClient jdbc) {
    String audit = "created_at timestamptz not null default now(), created_by uuid";
    jdbc.sql("create schema " + FIXTURE).update();
    for (String table :
        new String[] {
          // Follows every convention.
          "good (id uuid primary key default uuidv7(), tenant_id uuid not null,"
              + " unit_price numeric(19,4) not null, qty numeric(14,3) not null,"
              + " tax_rate numeric(7,4), status text check (status in ('OPEN', 'DONE')),"
              + " archived_at timestamptz, "
              + audit
              + ", updated_at timestamptz, updated_by uuid, version bigint not null default 0)",
          // An ordered log may be keyed by seq bigint, generated as identity.
          "good_log (seq bigint generated always as identity primary key,"
              + " tenant_id uuid not null, "
              + audit
              + ")",
          "no_rls (id uuid primary key default uuidv7(), tenant_id uuid not null, " + audit + ")",
          "open_policy (id uuid primary key default uuidv7(), tenant_id uuid not null, "
              + audit
              + ")",
          "serial_key (id integer primary key, " + audit + ")",
          "local_time (id uuid primary key default uuidv7(), opened_at timestamp, " + audit + ")",
          "float_price (id uuid primary key default uuidv7(), discount double precision, "
              + audit
              + ")",
          "short_money (id uuid primary key default uuidv7(), unit_price numeric(10,2), "
              + audit
              + ")",
          "no_version (id uuid primary key default uuidv7(), updated_at timestamptz,"
              + " updated_by uuid, "
              + audit
              + ")",
          "camel_case (id uuid primary key default uuidv7(), \"heldBy\" uuid, " + audit + ")"
        }) {
      jdbc.sql("create table " + FIXTURE + "." + table).update();
    }
    jdbc.sql("create type " + FIXTURE + ".sale_status as enum ('OPEN', 'DONE')").update();
    String openPolicy = FIXTURE + ".open_policy";
    jdbc.sql("alter table " + openPolicy + " enable row level security").update();
    jdbc.sql("alter table " + openPolicy + " force row level security").update();
    jdbc.sql("create policy everyone on " + openPolicy + " using (true)").update();
    for (String table : new String[] {"good", "good_log"}) {
      String name = FIXTURE + "." + table;
      jdbc.sql("alter table " + name + " enable row level security").update();
      jdbc.sql("alter table " + name + " force row level security").update();
      jdbc.sql(
              "create policy tenant_isolation on "
                  + name
                  + " using (tenant_id = current_setting('app.tenant_id', true)::uuid)")
          .update();
    }
  }

  @Test
  void theMigratedSchemaFollowsEveryConvention() {
    assertThat(SchemaConventions.check(jdbc, "public")).isEmpty();
  }

  static Iterable<String> rules() {
    return SchemaConventions.rules().keySet();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("rules")
  void eachConventionFailsOnItsBadExample(String rule) {
    assertThat(SchemaConventions.rules().get(rule).apply(jdbc, FIXTURE))
        .anySatisfy(violation -> assertThat(violation).contains(EXPECTED.get(rule)));
  }

  /** DB-08: a policy must filter on the tenant; one that doesn't would open the whole table. */
  @Test
  void aPolicyThatIgnoresTheTenantIsCaught() {
    assertThat(SchemaConventions.rowLevelSecurity(jdbc, FIXTURE))
        .contains("open_policy: has a policy that doesn't filter on app.tenant_id");
  }

  @Test
  void everyConventionHasABadExample() {
    assertThat(EXPECTED).containsOnlyKeys(SchemaConventions.rules().keySet());
  }

  @Test
  void theGoodTableBreaksNoConvention() {
    assertThat(SchemaConventions.check(jdbc, FIXTURE))
        .noneMatch(v -> v.contains(" good.") || v.contains(": good") || v.contains("good_log"));
  }
}
