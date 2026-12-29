// The register's local database on Android (REGA-09): SQLite with SQLCipher through the community
// plugin, the same schema and migrations as Windows (@retailos/register-core). The key is a random
// 32-byte passphrase made on the first start and kept by the plugin in EncryptedSharedPreferences,
// under a master key in the Android Keystore; the app never stores it anywhere else. As on Windows,
// a database whose key is gone is never given a new one, since that would hide unsent sales.
// ../Doc/security.html#register-security.
import {
  MIGRATIONS,
  MigrationError,
  SCHEMA_MIGRATION_TABLE,
  checksum,
  pendingMigrations,
  type Applied,
  type Migration,
} from "@retailos/register-core";
import type { DatabaseProblem } from "../shell";

/** The database's name; the plugin keeps it as registerSQLite.db in the app's own storage. */
export const DATABASE = "register";

/** An open connection, as much of the plugin's as this needs. */
export interface Connection {
  execute(sql: string): Promise<void>;
  query<T>(sql: string, values?: unknown[]): Promise<T[]>;
  run(sql: string, values: unknown[]): Promise<void>;
  begin(): Promise<void>;
  commit(): Promise<void>;
  rollback(): Promise<void>;
  close(): Promise<void>;
}

/** The plugin, as much of it as this needs (native.ts adapts the real one). */
export interface NativeSqlite {
  /** Whether a passphrase is kept in the Keystore-backed store; throws if that store can't be read. */
  isSecretStored(): Promise<boolean>;
  /** Keeps a passphrase there; throws if the device can't protect it. */
  setSecret(passphrase: string): Promise<void>;
  /** Whether the database file is there. */
  exists(database: string): Promise<boolean>;
  /** Opens it encrypted with the kept passphrase. */
  open(database: string): Promise<Connection>;
}

export class AndroidDatabaseError extends Error {
  constructor(
    readonly problem: DatabaseProblem,
    message: string,
    options?: ErrorOptions,
  ) {
    super(message, options);
    this.name = "AndroidDatabaseError";
  }
}

/** 32 random bytes as hex, for the passphrase. */
export function newPassphrase(random: (bytes: Uint8Array) => Uint8Array): string {
  return Array.from(random(new Uint8Array(32)), (b) => b.toString(16).padStart(2, "0")).join("");
}

async function migrate(db: Connection, migrations: readonly Migration[]): Promise<number> {
  await db.execute(SCHEMA_MIGRATION_TABLE);
  const applied = await db.query<Applied>(
    "select version, name, checksum from schema_migration order by version",
  );
  let pending: Migration[];
  try {
    pending = pendingMigrations(applied, migrations);
  } catch (error) {
    if (error instanceof MigrationError) {
      throw new AndroidDatabaseError(error.problem, error.message, { cause: error });
    }
    throw error;
  }
  for (const migration of pending) {
    await db.begin();
    try {
      await db.execute(migration.sql);
      await db.run(
        "insert into schema_migration (version, name, checksum, applied_at) values (?, ?, ?, ?)",
        [migration.version, migration.name, checksum(migration), new Date().toISOString()],
      );
      await db.commit();
    } catch (error) {
      await db.rollback().catch(() => undefined);
      throw error;
    }
  }
  return migrations.length;
}

/**
 * Opens the encrypted database, making its key on the first start, and brings its schema up to
 * date. Throws an AndroidDatabaseError saying why it can't.
 */
export async function openAndroidDatabase(
  native: NativeSqlite,
  random: (bytes: Uint8Array) => Uint8Array,
  migrations: readonly Migration[] = MIGRATIONS,
): Promise<{ db: Connection; schemaVersion: number }> {
  let stored: boolean;
  try {
    stored = await native.isSecretStored();
  } catch (error) {
    throw new AndroidDatabaseError("KEY_UNREADABLE", "The Keystore-backed store can't be read", {
      cause: error,
    });
  }
  if (!stored) {
    if (await native.exists(DATABASE)) {
      throw new AndroidDatabaseError("KEY_MISSING", "The database is there but its key isn't");
    }
    try {
      await native.setSecret(newPassphrase(random));
    } catch (error) {
      throw new AndroidDatabaseError("NOT_PROTECTED", "The device can't protect a key", {
        cause: error,
      });
    }
  }

  let db: Connection;
  try {
    db = await native.open(DATABASE);
    // A wrong key fails at the first read.
    await db.query("select count(*) as n from sqlite_master");
  } catch (error) {
    throw new AndroidDatabaseError("WRONG_KEY", "The key doesn't open this database", {
      cause: error,
    });
  }
  // The plugin turns foreign keys on. Unlike Windows (WAL), it keeps SQLite's rollback journal with
  // full sync: as durable, a little slower to write.
  try {
    const schemaVersion = await migrate(db, migrations);
    return { db, schemaVersion };
  } catch (error) {
    await db.close().catch(() => undefined);
    if (error instanceof AndroidDatabaseError) throw error;
    throw new AndroidDatabaseError("FAILED", "The database can't be brought up to date", {
      cause: error,
    });
  }
}
