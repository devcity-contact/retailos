// The register's local schema (REGA-02), as numbered migrations run in order when the app starts.
// Like the server's Flyway scripts they are expand-only and never edited once released: the database
// keeps each one's checksum and refuses to start if one changed. Add the next version at the end.
// Tables come with their tasks (../Doc/data-model.html#local-schema). The Android shell runs the same
// list from @retailos/register-core (REGA-09); this copy is compiled for Node, and schema.test.ts keeps
// the two equal, so add a migration to both in one change.
import { createHash } from "node:crypto";
import type { Database } from "better-sqlite3-multiple-ciphers";
import { DatabaseError } from "./problem.js";

export interface Migration {
  version: number;
  name: string;
  sql: string;
}

export const MIGRATIONS: readonly Migration[] = [
  {
    version: 1,
    name: "local_meta",
    // Facts about this database itself, e.g. which app version created it.
    sql: "create table local_meta (key text primary key, value text not null) strict;",
  },
  {
    version: 2,
    name: "device_identity",
    // The register's enrollment (REGA-03): which shop, branch and register it is, and its key pair.
    // The private key is its credential for device tokens (DEVC-04); it never leaves this database.
    // One row: a register is enrolled once. receipt_sequence starts where the server says (INV-06).
    sql: `create table device_identity (
            id integer primary key check (id = 1),
            device_id text not null,
            tenant_id text not null,
            register_id text not null,
            register_code text not null,
            branch_id text not null,
            branch_code text not null,
            private_key blob not null,
            public_key text not null,
            enrolled_at text not null
          ) strict;
          create table receipt_sequence (
            register_id text primary key,
            next_seq integer not null check (next_seq >= 1)
          ) strict;`,
  },
  {
    // REGA-06: this register's settings (R-20), one JSON value per section, and its own audit
    // entries for push sync to send to the server's audit log. An entry is never changed; push sync
    // may remove one once the server has it.
    version: 3,
    name: "device_setting",
    sql: `create table device_setting (
            key text primary key,
            value text not null,
            updated_at text not null,
            updated_by text not null
          ) strict;
          create table local_audit (
            id text primary key,
            occurred_at text not null,
            actor_id text not null,
            action text not null,
            entity text not null,
            entity_id text not null,
            before text,
            after text
          ) strict;
          create trigger local_audit_append_only_update before update on local_audit
            begin select raise(abort, 'local_audit is append-only'); end;`,
  },
];

const checksum = (migration: Migration) => createHash("sha256").update(migration.sql).digest("hex");

/** Runs the migrations the database hasn't had, each in its own transaction; returns its version. */
export function migrate(db: Database, migrations: readonly Migration[] = MIGRATIONS): number {
  migrations.forEach((migration, index) => {
    if (migration.version !== index + 1) {
      throw new Error(`Migration ${migration.name} should be version ${index + 1}`);
    }
  });
  db.exec(
    `create table if not exists schema_migration (
       version integer primary key,
       name text not null,
       checksum text not null,
       applied_at text not null
     ) strict`,
  );
  const applied = db
    .prepare("select version, name, checksum from schema_migration order by version")
    .all() as { version: number; name: string; checksum: string }[];
  for (const row of applied) {
    const known = migrations[row.version - 1];
    if (!known) {
      throw new DatabaseError(
        "TOO_NEW",
        `The database is at version ${applied.length}; this app knows ${migrations.length}`,
      );
    }
    if (known.name !== row.name || checksum(known) !== row.checksum) {
      throw new DatabaseError("MIGRATION_CHANGED", `Migration ${row.version} was changed`);
    }
  }
  const record = db.prepare(
    "insert into schema_migration (version, name, checksum, applied_at) values (?, ?, ?, ?)",
  );
  for (const migration of migrations.slice(applied.length)) {
    db.transaction(() => {
      db.exec(migration.sql);
      record.run(migration.version, migration.name, checksum(migration), new Date().toISOString());
    })();
  }
  return migrations.length;
}
