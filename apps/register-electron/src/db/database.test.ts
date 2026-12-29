// The encrypted local database (REGA-02), with the real SQLCipher build in Node. The key protector
// is a stand-in: the app's is Windows DPAPI (safeStorage), checked by e2e/shell.spec.ts.
import Database from "better-sqlite3-multiple-ciphers";
import { existsSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { openEncrypted, openRegisterDatabase, problemOf } from "./database.js";
import { KEY_BYTES, databaseKey, type KeyProtector } from "./key.js";
import { MIGRATIONS, migrate, type Migration } from "./migrations.js";

/** "Wraps" by XOR with a fixed byte: enough to tell wrapped from clear in a test. */
const protector = (available = true): KeyProtector => ({
  available: () => available,
  protect: (plain) => Buffer.concat([Buffer.from("W1"), plain.map((byte) => byte ^ 0x5a)]),
  unprotect: (wrapped) => {
    if (wrapped.subarray(0, 2).toString() !== "W1") throw new Error("not ours");
    return Buffer.from(wrapped.subarray(2).map((byte) => byte ^ 0x5a));
  },
});

let dir: string;
beforeEach(() => {
  dir = mkdtempSync(join(tmpdir(), "retailos-db-"));
});
afterEach(() => {
  rmSync(dir, { recursive: true, force: true });
});

describe("the key", () => {
  it("is made for a new database and kept only wrapped", () => {
    const keyFile = join(dir, "register.key");
    const key = databaseKey(keyFile, join(dir, "register.db"), protector());

    expect(key).toHaveLength(KEY_BYTES);
    const stored = readFileSync(keyFile);
    expect(stored.includes(key)).toBe(false);
    expect(databaseKey(keyFile, join(dir, "register.db"), protector())).toEqual(key);
  });

  it("is never stored when Windows can't protect it", () => {
    expect(() => databaseKey(join(dir, "k"), join(dir, "d"), protector(false))).toThrow(
      expect.objectContaining({ problem: "NOT_PROTECTED" }),
    );
    expect(existsSync(join(dir, "k"))).toBe(false);
  });

  it("isn't replaced when the database is there without it", () => {
    writeFileSync(join(dir, "register.db"), "");
    expect(() =>
      databaseKey(join(dir, "register.key"), join(dir, "register.db"), protector()),
    ).toThrow(expect.objectContaining({ problem: "KEY_MISSING" }));
    expect(existsSync(join(dir, "register.key"))).toBe(false);
  });

  it("can't be unwrapped by another user or computer", () => {
    writeFileSync(join(dir, "register.key"), "someone else's");
    expect(() =>
      databaseKey(join(dir, "register.key"), join(dir, "register.db"), protector()),
    ).toThrow(expect.objectContaining({ problem: "KEY_UNREADABLE" }));
  });
});

describe("the database", () => {
  it("is encrypted on disk, and opens again with its key", () => {
    const first = openRegisterDatabase(dir, protector());
    first.db.prepare("insert into local_meta values ('marker', 'Galle Fort Books')").run();
    first.db.close();

    const file = readFileSync(join(dir, "register.db"));
    expect(file.subarray(0, 15).toString("latin1")).not.toBe("SQLite format 3");
    expect(file.includes("Galle Fort Books")).toBe(false);

    const again = openRegisterDatabase(dir, protector());
    expect(again.db.prepare("select value from local_meta where key = 'marker'").get()).toEqual({
      value: "Galle Fort Books",
    });
    expect(again.db.pragma("journal_mode", { simple: true })).toBe("wal");
    expect(again.db.pragma("synchronous", { simple: true })).toBe(2);
    expect(again.db.pragma("foreign_keys", { simple: true })).toBe(1);
    again.db.close();
  });

  it("can't be read by plain SQLite", () => {
    openRegisterDatabase(dir, protector()).db.close();
    const plain = new Database(join(dir, "register.db"));
    expect(() => plain.prepare("select * from sqlite_master").all()).toThrow(/not a database/);
    plain.close();
  });

  it("refuses the wrong key", () => {
    const file = join(dir, "x.db");
    openEncrypted(file, Buffer.alloc(KEY_BYTES, 1)).close();
    expect(() => openEncrypted(file, Buffer.alloc(KEY_BYTES, 2))).toThrow(
      expect.objectContaining({ problem: "WRONG_KEY" }),
    );
  });

  it("says what went wrong, and nothing else", () => {
    writeFileSync(join(dir, "register.key"), "someone else's");
    let caught: unknown;
    try {
      openRegisterDatabase(dir, protector());
    } catch (error) {
      caught = error;
    }
    expect(problemOf(caught)).toBe("KEY_UNREADABLE");
    expect(problemOf(new Error("disk full"))).toBe("FAILED");
  });
});

describe("migrations", () => {
  const open = () => openEncrypted(join(dir, "m.db"), Buffer.alloc(KEY_BYTES, 7));
  const next = MIGRATIONS.length + 1;
  const more: Migration[] = [
    ...MIGRATIONS,
    { version: next, name: "note", sql: "create table note (id integer primary key) strict;" },
  ];

  it("run in order, once each", () => {
    const db = open();
    expect(migrate(db)).toBe(MIGRATIONS.length);
    expect(migrate(db, more)).toBe(next);
    expect(migrate(db, more)).toBe(next);
    const versions = db.prepare("select version, name from schema_migration").all();
    expect(versions).toEqual([
      ...MIGRATIONS.map(({ version, name }) => ({ version, name })),
      { version: next, name: "note" },
    ]);
    db.close();
  });

  it("refuse a database a newer app has used", () => {
    const db = open();
    migrate(db, more);
    expect(() => migrate(db)).toThrow(expect.objectContaining({ problem: "TOO_NEW" }));
    db.close();
  });

  it("refuse one that was changed after it ran", () => {
    const db = open();
    migrate(db);
    const [first] = MIGRATIONS;
    if (!first) throw new Error("no migrations");
    const edited = [{ ...first, sql: `${first.sql} -- edited` }];
    expect(() => migrate(db, edited)).toThrow(
      expect.objectContaining({ problem: "MIGRATION_CHANGED" }),
    );
    db.close();
  });

  it("leave nothing behind when one fails", () => {
    const db = open();
    const broken = [...MIGRATIONS, { version: next, name: "broken", sql: "create table oops (;" }];
    expect(() => migrate(db, broken)).toThrow();
    expect(db.prepare("select max(version) as version from schema_migration").get()).toEqual({
      version: MIGRATIONS.length,
    });
    db.close();
  });

  it("must be numbered 1, 2, 3…", () => {
    const db = open();
    expect(() => migrate(db, [{ version: 2, name: "skip", sql: "" }])).toThrow(/version 1/);
    db.close();
  });
});
