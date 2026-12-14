package com.devcity.retailos.platform;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * DB-03: the SQL conventions of ../Doc/data-model.html#conventions, checked on a migrated schema.
 * {@code SchemaConventionsIT} runs every rule on the real schema after the migrations, and on a
 * fixture schema of deliberately bad tables to prove each rule catches what it should.
 *
 * <p>Each rule reads PostgreSQL's catalog and returns its violations as {@code table.column: what
 * is wrong}. Tables whose shape belongs to a library (Flyway, Spring Modulith, ShedLock) and
 * partitions (checked through their parent) are left out.
 */
final class SchemaConventions {

  /** Tables whose columns a library decides, not us. */
  static final Set<String> LIBRARY_TABLES =
      Set.of("flyway_schema_history", "event_publication", "shedlock");

  static final Pattern SNAKE_CASE = Pattern.compile("[a-z][a-z0-9]*(_[a-z0-9]+)*");

  /** Money columns by name: numeric(19,4) (INV-03). */
  static final Pattern MONEY = Pattern.compile("(.+_)?(amount|total|price|cost|balance)");

  /** Quantity columns by name: numeric(14,3). */
  static final Pattern QUANTITY = Pattern.compile("(.+_)?(qty|quantity)");

  private SchemaConventions() {}

  /** Every rule by a short, stable name. */
  static Map<String, BiFunction<JdbcClient, String, List<String>>> rules() {
    Map<String, BiFunction<JdbcClient, String, List<String>>> rules = new LinkedHashMap<>();
    rules.put("uuid-v7-ids", SchemaConventions::uuidV7Ids);
    rules.put("utc-times", SchemaConventions::utcTimes);
    rules.put("exact-decimals", SchemaConventions::exactDecimals);
    rules.put("money-and-quantity-scale", SchemaConventions::moneyAndQuantityScale);
    rules.put("audit-columns", SchemaConventions::auditColumns);
    rules.put("snake-case-names", SchemaConventions::snakeCaseNames);
    rules.put("text-enums", SchemaConventions::textEnums);
    rules.put("row-level-security", SchemaConventions::rowLevelSecurity);
    return rules;
  }

  /** Every violation of every rule in the schema, as "rule: violation". */
  static List<String> check(JdbcClient jdbc, String schema) {
    List<String> all = new ArrayList<>();
    rules()
        .forEach((name, rule) -> rule.apply(jdbc, schema).forEach(v -> all.add(name + ": " + v)));
    return all;
  }

  /**
   * A single-column primary key is {@code id uuid}, defaulting to {@code uuidv7()}; or, for an
   * ordered log such as audit_log or sync_change_log, {@code seq bigint} generated as identity.
   */
  static List<String> uuidV7Ids(JdbcClient jdbc, String schema) {
    List<String> violations = new ArrayList<>();
    for (Map<String, Object> key :
        jdbc.sql(
                """
                select t.relname as table_name,
                       array_length(k.conkey, 1) as key_columns,
                       a.attname as column_name,
                       format_type(a.atttypid, a.atttypmod) as data_type,
                       pg_get_expr(d.adbin, d.adrelid) as column_default,
                       a.attidentity as identity
                  from pg_class t
                  join pg_namespace n on n.oid = t.relnamespace
                  left join pg_constraint k on k.conrelid = t.oid and k.contype = 'p'
                  left join pg_attribute a on a.attrelid = t.oid and a.attnum = k.conkey[1]
                  left join pg_attrdef d on d.adrelid = t.oid and d.adnum = a.attnum
                 where n.nspname = :schema and t.relkind in ('r', 'p') and not t.relispartition
                 order by t.relname
                """)
            .param("schema", schema)
            .query()
            .listOfRows()) {
      String table = (String) key.get("table_name");
      if (LIBRARY_TABLES.contains(table)) {
        continue;
      }
      if (key.get("key_columns") == null) {
        violations.add(table + ": has no primary key");
      } else if (((Number) key.get("key_columns")).intValue() == 1) {
        String column = table + "." + key.get("column_name");
        if ("seq".equals(key.get("column_name"))
            && "bigint".equals(key.get("data_type"))
            && "a".equals(String.valueOf(key.get("identity")))) {
          continue;
        }
        if (!"id".equals(key.get("column_name"))) {
          violations.add(
              column + ": the primary key is named " + key.get("column_name") + ", not id");
        }
        if (!"uuid".equals(key.get("data_type"))) {
          violations.add(column + ": the primary key is " + key.get("data_type") + ", not uuid");
        }
        if (!"uuidv7()".equals(key.get("column_default"))) {
          violations.add(column + ": the primary key has no default uuidv7()");
        }
      }
    }
    return violations;
  }

  /** Times are timestamptz (INV-15): never a timestamp without a time zone, and every *_at. */
  static List<String> utcTimes(JdbcClient jdbc, String schema) {
    return columns(jdbc, schema).stream()
        .filter(c ->
            c.type().equals("timestamp without time zone")
                || (c.name().endsWith("_at") && !c.type().equals("timestamp with time zone")))
        .map(c -> c.qualified() + ": is " + c.type() + ", not timestamptz")
        .toList();
  }

  /** No floating point or money type, and every numeric has its precision and scale (INV-03). */
  static List<String> exactDecimals(JdbcClient jdbc, String schema) {
    return columns(jdbc, schema).stream()
        .filter(c ->
            c.type().equals("real")
                || c.type().equals("double precision")
                || c.type().equals("money")
                || c.type().equals("numeric"))
        .map(c -> c.qualified() + ": is " + c.type() + "; decimals are numeric(p,s)")
        .toList();
  }

  /** Money columns are numeric(19,4), quantity columns numeric(14,3), by their names. */
  static List<String> moneyAndQuantityScale(JdbcClient jdbc, String schema) {
    List<String> violations = new ArrayList<>();
    for (Column c : columns(jdbc, schema)) {
      if (MONEY.matcher(c.name()).matches() && !c.type().equals("numeric(19,4)")) {
        violations.add(c.qualified() + ": money is numeric(19,4), not " + c.type());
      }
      if (QUANTITY.matcher(c.name()).matches() && !c.type().equals("numeric(14,3)")) {
        violations.add(c.qualified() + ": a quantity is numeric(14,3), not " + c.type());
      }
    }
    return violations;
  }

  /**
   * Every table has created_at (timestamptz, not null) and created_by (uuid). A table that can
   * change, which updated_at shows, also has updated_by (uuid) and version (not null).
   */
  static List<String> auditColumns(JdbcClient jdbc, String schema) {
    Map<String, Map<String, Column>> tables = new LinkedHashMap<>();
    for (Column c : columns(jdbc, schema)) {
      tables.computeIfAbsent(c.table(), t -> new LinkedHashMap<>()).put(c.name(), c);
    }
    List<String> violations = new ArrayList<>();
    tables.forEach((table, columns) -> {
      require(violations, table, columns, "created_at", "timestamp with time zone", true);
      require(violations, table, columns, "created_by", "uuid", false);
      if (columns.containsKey("updated_at")) {
        require(violations, table, columns, "updated_by", "uuid", false);
        Column version = columns.get("version");
        if (version == null
            || !Set.of("integer", "bigint").contains(version.type())
            || version.nullable()) {
          violations.add(
              table
                  + ".version: a table with updated_at needs version, a not-null"
                  + " integer or bigint (optimistic locking, CORE-07)");
        }
      }
    });
    return violations;
  }

  private static void require(
      List<String> violations,
      String table,
      Map<String, Column> columns,
      String name,
      String type,
      boolean notNull) {
    Column column = columns.get(name);
    if (column == null) {
      violations.add(table + "." + name + ": missing");
    } else if (!column.type().equals(type) || (notNull && column.nullable())) {
      violations.add(
          table
              + "."
              + name
              + ": should be "
              + type
              + (notNull ? " not null" : "")
              + ", is "
              + column.type()
              + (column.nullable() ? "" : " not null"));
    }
  }

  /** Table and column names are snake_case. */
  static List<String> snakeCaseNames(JdbcClient jdbc, String schema) {
    List<String> violations = new ArrayList<>();
    for (Column c : columns(jdbc, schema)) {
      if (!SNAKE_CASE.matcher(c.table()).matches()
          && !violations.contains(c.table() + ": not snake_case")) {
        violations.add(c.table() + ": not snake_case");
      }
      if (!SNAKE_CASE.matcher(c.name()).matches()) {
        violations.add(c.qualified() + ": not snake_case");
      }
    }
    return violations;
  }

  /** Enums are text with a CHECK constraint, never a PostgreSQL enum type: easier to extend. */
  static List<String> textEnums(JdbcClient jdbc, String schema) {
    return jdbc
        .sql(
            """
            select t.typname from pg_type t join pg_namespace n on n.oid = t.typnamespace
             where n.nspname = :schema and t.typtype = 'e' order by t.typname
            """)
        .param("schema", schema)
        .query(String.class)
        .list()
        .stream()
        .map(type -> type + ": an enum type; use text with a CHECK constraint")
        .toList();
  }

  /**
   * Every table with tenant_id, and tenant itself, has row-level security enabled and forced, with
   * at least one policy (INV-01): a query that forgets the tenant sees nothing.
   */
  static List<String> rowLevelSecurity(JdbcClient jdbc, String schema) {
    return jdbc
        .sql(
            """
            select t.relname, t.relrowsecurity, t.relforcerowsecurity,
                   (select count(*) from pg_policy p where p.polrelid = t.oid) as policies,
                   (select count(*) from pg_policy p where p.polrelid = t.oid
                       and (coalesce(pg_get_expr(p.polqual, p.polrelid), '') not like '%app.tenant_id%'
                            or (p.polwithcheck is not null
                                and pg_get_expr(p.polwithcheck, p.polrelid) not like '%app.tenant_id%')))
                     as stray
              from pg_class t join pg_namespace n on n.oid = t.relnamespace
             where n.nspname = :schema and t.relkind in ('r', 'p') and not t.relispartition
               and (t.relname = 'tenant' or exists (
                    select from pg_attribute a where a.attrelid = t.oid
                       and a.attname = 'tenant_id' and not a.attisdropped))
             order by t.relname
            """)
        .param("schema", schema)
        .query((rs, row) -> {
          String table = rs.getString(1);
          if (!rs.getBoolean(2)) {
            return table + ": row-level security isn't enabled";
          }
          if (!rs.getBoolean(3)) {
            return table + ": row-level security isn't forced";
          }
          if (rs.getLong(4) == 0) {
            return table + ": has no row-level security policy";
          }
          // Permissive policies are OR-ed: one that ignores the tenant opens the whole table.
          return rs.getLong(5) > 0
              ? table + ": has a policy that doesn't filter on app.tenant_id"
              : null;
        })
        .list()
        .stream()
        .filter(java.util.Objects::nonNull)
        .toList();
  }

  record Column(String table, String name, String type, boolean nullable) {
    String qualified() {
      return table + "." + name;
    }
  }

  /** Every column of every table we own in the schema, in table and column order. */
  static List<Column> columns(JdbcClient jdbc, String schema) {
    return jdbc
        .sql(
            """
            select t.relname, a.attname, format_type(a.atttypid, a.atttypmod), not a.attnotnull
              from pg_attribute a
              join pg_class t on t.oid = a.attrelid
              join pg_namespace n on n.oid = t.relnamespace
             where n.nspname = :schema and t.relkind in ('r', 'p') and not t.relispartition
               and a.attnum > 0 and not a.attisdropped
             order by t.relname, a.attnum
            """)
        .param("schema", schema)
        .query((rs, row) ->
            new Column(rs.getString(1), rs.getString(2), rs.getString(3), rs.getBoolean(4)))
        .list()
        .stream()
        .filter(c -> !LIBRARY_TABLES.contains(c.table()))
        .toList();
  }
}
