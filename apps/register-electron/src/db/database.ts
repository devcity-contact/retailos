// The register's local database (REGA-02): SQLite with SQLCipher (AES-256), in the main process
// only, never in the page. WAL with full sync: a sale is on disk before the screen says so, and a
// power cut leaves it whole or not there (../Doc/offline-sync.html).
import Database from "better-sqlite3-multiple-ciphers";
import { join } from "node:path";
import { databaseKey, type KeyProtector } from "./key.js";
import { MIGRATIONS, migrate, type Migration } from "./migrations.js";
import { DatabaseError } from "./problem.js";

export type { Database } from "better-sqlite3-multiple-ciphers";

/** Opens an encrypted database with its raw 32-byte key; refuses one the key doesn't open. */
export function openEncrypted(file: string, key: Buffer): Database.Database {
  const db = new Database(file);
  try {
    db.pragma("cipher = 'sqlcipher'");
    db.pragma("legacy = 4");
    db.pragma(`key = "x'${key.toString("hex")}'"`);
    try {
      db.prepare("select count(*) from sqlite_master").get();
    } catch (error) {
      if ((error as { code?: string }).code === "SQLITE_NOTADB") {
        throw new DatabaseError("WRONG_KEY", "The key doesn't open this database", {
          cause: error,
        });
      }
      throw error;
    }
    db.pragma("journal_mode = WAL");
    db.pragma("synchronous = FULL");
    db.pragma("foreign_keys = ON");
    db.pragma("busy_timeout = 5000");
    return db;
  } catch (error) {
    db.close();
    throw error;
  }
}

export interface RegisterDatabase {
  db: Database.Database;
  schemaVersion: number;
}

/** The register's database in `dir` (register.db, its key in register.key), migrated. */
export function openRegisterDatabase(
  dir: string,
  protector: KeyProtector,
  migrations: readonly Migration[] = MIGRATIONS,
): RegisterDatabase {
  const file = join(dir, "register.db");
  const key = databaseKey(join(dir, "register.key"), file, protector);
  let db: Database.Database;
  try {
    db = openEncrypted(file, key);
  } finally {
    key.fill(0);
  }
  try {
    return { db, schemaVersion: migrate(db, migrations) };
  } catch (error) {
    db.close();
    throw error;
  }
}

/** The problem to show for a failure to open the database. */
export function problemOf(error: unknown) {
  return error instanceof DatabaseError ? error.problem : "FAILED";
}
