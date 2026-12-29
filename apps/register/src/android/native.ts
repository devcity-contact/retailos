// The community SQLite plugin (REGA-09), adapted to database.ts's NativeSqlite. Encryption is on in
// capacitor.config.ts (plugins.CapacitorSQLite.androidIsEncryption); "secret" mode opens a database
// with the passphrase the plugin keeps under the Android Keystore.
import { CapacitorSQLite, SQLiteConnection } from "@capacitor-community/sqlite";
import type { Connection, NativeSqlite } from "./database";

export function nativeSqlite(): NativeSqlite {
  const sqlite = new SQLiteConnection(CapacitorSQLite);
  return {
    isSecretStored: async () => (await sqlite.isSecretStored()).result === true,
    setSecret: (passphrase) => sqlite.setEncryptionSecret(passphrase),
    exists: async (database) => (await sqlite.isDatabase(database)).result === true,
    open: async (database): Promise<Connection> => {
      const db = await sqlite.createConnection(database, true, "secret", 1, false);
      await db.open();
      return {
        execute: async (sql) => {
          // Each migration runs in our own transaction, so not one of the plugin's.
          await db.execute(sql, false);
        },
        query: async <T>(sql: string, values: unknown[] = []) =>
          ((await db.query(sql, values)).values ?? []) as T[],
        run: async (sql, values) => {
          await db.run(sql, values, false);
        },
        begin: async () => {
          await db.beginTransaction();
        },
        commit: async () => {
          await db.commitTransaction();
        },
        rollback: async () => {
          await db.rollbackTransaction();
        },
        close: async () => {
          await sqlite.closeConnection(database, false);
        },
      };
    },
  };
}
