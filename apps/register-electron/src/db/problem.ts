// Why the register's local database can't be opened (REGA-02). The register UI says what to do for
// each (register.database.* in packages/i18n); nothing here holds the key or the data.

export type DatabaseProblem =
  /** Windows can't protect a key for this user (DPAPI isn't available): nothing is stored in clear. */
  | "NOT_PROTECTED"
  /** The database is there but its key file isn't: it was deleted, or the database was copied here. */
  | "KEY_MISSING"
  /** The key file can't be unwrapped: another Windows user or another computer. */
  | "KEY_UNREADABLE"
  /** The key doesn't open the database: the files don't belong together. */
  | "WRONG_KEY"
  /** The database was used by a newer version of the app. */
  | "TOO_NEW"
  /** A migration the database has already run was changed since: never edit one, add another. */
  | "MIGRATION_CHANGED"
  /** Anything else, e.g. the disk is full or the file is damaged. */
  | "FAILED";

export class DatabaseError extends Error {
  constructor(
    readonly problem: DatabaseProblem,
    message: string,
    options?: ErrorOptions,
  ) {
    super(message, options);
    this.name = "DatabaseError";
  }
}
