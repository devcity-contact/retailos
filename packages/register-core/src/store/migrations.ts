// The register's local schema (REGA-02 onward), the same on Windows and Android (REGA-09): numbered
// migrations, run in order, expand-only, and never edited once released, since each one's SHA-256
// is kept in schema_migration and checked at every start. ../Doc/data-model.html (the register's
// local schema).
//
// The Windows shell compiles its own copy (apps/register-electron/src/db/migrations.ts, built by tsc
// for Node); its tests keep the two equal, so a migration is added in both places in one change.
import { sha256Hex } from "./sha256.js";

export interface Migration {
  version: number;
  name: string;
  sql: string;
}

export const MIGRATIONS: readonly Migration[] = [
  {
    version: 1,
    name: "local_meta",
    sql: "create table local_meta (key text primary key, value text not null) strict;",
  },
  {
    version: 2,
    name: "device_identity",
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

/** The table that records which migrations ran. */
export const SCHEMA_MIGRATION_TABLE = `create table if not exists schema_migration (
       version integer primary key,
       name text not null,
       checksum text not null,
       applied_at text not null
     ) strict`;

/** A migration's checksum: the SHA-256 of its SQL, as hex. */
export const checksum = (migration: Migration): string => sha256Hex(migration.sql);

/** A migration the database has run, as schema_migration records it. */
export interface Applied {
  version: number;
  name: string;
  checksum: string;
}

/** Why the database can't be brought up to date. */
export type MigrationProblem =
  /** The database was used by a newer version of the app. */
  | "TOO_NEW"
  /** A migration the database has already run was changed since: never edit one, add another. */
  | "MIGRATION_CHANGED";

export class MigrationError extends Error {
  constructor(
    readonly problem: MigrationProblem,
    message: string,
  ) {
    super(message);
    this.name = "MigrationError";
  }
}

/**
 * The migrations a database still needs, in order, given those it ran. Throws a MigrationError if it
 * is newer than this app, or one it ran was changed since.
 */
export function pendingMigrations(
  applied: readonly Applied[],
  migrations: readonly Migration[] = MIGRATIONS,
): Migration[] {
  migrations.forEach((migration, index) => {
    if (migration.version !== index + 1) {
      throw new Error(`Migration ${migration.name} should be version ${index + 1}`);
    }
  });
  for (const row of applied) {
    const known = migrations[row.version - 1];
    if (!known) {
      throw new MigrationError(
        "TOO_NEW",
        `The database is at version ${applied.length}; this app knows ${migrations.length}`,
      );
    }
    if (known.name !== row.name || checksum(known) !== row.checksum) {
      throw new MigrationError("MIGRATION_CHANGED", `Migration ${row.version} was changed`);
    }
  }
  return migrations.slice(applied.length);
}
