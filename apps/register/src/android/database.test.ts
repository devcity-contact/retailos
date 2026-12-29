// The Android database's opening (REGA-09) against a stand-in for the plugin: the key made once and
// never replaced, the shared migrations run once each in their own transaction, and the refusals the
// problem screen explains. A real device runs it in the Android CI build's APK.
import { MIGRATIONS, checksum, type Applied } from "@retailos/register-core";
import { describe, expect, it } from "vitest";
import {
  AndroidDatabaseError,
  newPassphrase,
  openAndroidDatabase,
  type Connection,
  type NativeSqlite,
} from "./database";

interface Fake extends NativeSqlite {
  secrets: string[];
  log: string[];
  applied: Applied[];
}

function fake({
  secret = false,
  file = false,
  storeBroken = false,
  cantProtect = false,
  wrongKey = false,
  failOn = "",
  applied = [] as Applied[],
} = {}): Fake {
  const state: Fake = {
    secrets: secret ? ["kept"] : [],
    log: [],
    applied: [...applied],
    isSecretStored: () =>
      storeBroken
        ? Promise.reject(new Error("keystore"))
        : Promise.resolve(state.secrets.length > 0),
    setSecret: (passphrase) => {
      if (cantProtect) return Promise.reject(new Error("no keystore"));
      state.secrets.push(passphrase);
      return Promise.resolve();
    },
    exists: () => Promise.resolve(file),
    open: () => {
      const db: Connection = {
        execute: (sql) => {
          state.log.push(sql.trim().split(/\s+/).slice(0, 3).join(" "));
          return failOn && sql.includes(failOn)
            ? Promise.reject(new Error("disk full"))
            : Promise.resolve();
        },
        query: <T>(sql: string) => {
          if (sql.includes("sqlite_master")) {
            return wrongKey
              ? Promise.reject(new Error("file is not a database"))
              : Promise.resolve([] as T[]);
          }
          return Promise.resolve(state.applied as T[]);
        },
        run: (_sql, values) => {
          const [version, name, sum] = values as [number, string, string];
          state.applied.push({ version, name, checksum: sum });
          return Promise.resolve();
        },
        begin: () => (state.log.push("begin"), Promise.resolve()),
        commit: () => (state.log.push("commit"), Promise.resolve()),
        rollback: () => (state.log.push("rollback"), Promise.resolve()),
        close: () => (state.log.push("close"), Promise.resolve()),
      };
      return Promise.resolve(db);
    },
  };
  return state;
}

const random = (bytes: Uint8Array) => bytes.fill(0xab);
const problem = async (native: NativeSqlite) => {
  try {
    await openAndroidDatabase(native, random);
    return "opened";
  } catch (error) {
    return error instanceof AndroidDatabaseError ? error.problem : String(error);
  }
};

describe("the Android database", () => {
  it("makes a 32-byte key on the first start and runs every migration", async () => {
    const native = fake();
    const { schemaVersion } = await openAndroidDatabase(native, random);

    expect(native.secrets).toEqual(["ab".repeat(32)]);
    expect(schemaVersion).toBe(MIGRATIONS.length);
    expect(native.applied).toEqual(
      MIGRATIONS.map((m) => ({ version: m.version, name: m.name, checksum: checksum(m) })),
    );
    // Each migration in its own transaction.
    expect(native.log.filter((line) => line === "begin")).toHaveLength(MIGRATIONS.length);
    expect(native.log.filter((line) => line === "commit")).toHaveLength(MIGRATIONS.length);
  });

  it("opens with the kept key the next time, and runs nothing again", async () => {
    const done = MIGRATIONS.map((m) => ({
      version: m.version,
      name: m.name,
      checksum: checksum(m),
    }));
    const native = fake({ secret: true, file: true, applied: done });
    await openAndroidDatabase(native, random);
    expect(native.secrets).toEqual(["kept"]);
    expect(native.log).not.toContain("begin");
  });

  it("runs only the new migrations on a database from an older app", async () => {
    const first = MIGRATIONS.slice(0, 1).map((m) => ({
      version: m.version,
      name: m.name,
      checksum: checksum(m),
    }));
    const native = fake({ secret: true, file: true, applied: first });
    await openAndroidDatabase(native, random);
    expect(native.applied.map((row) => row.version)).toEqual(MIGRATIONS.map((m) => m.version));
  });

  it("never gives a database whose key is gone a new one (KEY_MISSING)", async () => {
    const native = fake({ secret: false, file: true });
    expect(await problem(native)).toBe("KEY_MISSING");
    expect(native.secrets).toEqual([]);
  });

  it.each([
    ["the Keystore-backed store can't be read", { storeBroken: true }, "KEY_UNREADABLE"],
    ["the device can't protect a key", { cantProtect: true }, "NOT_PROTECTED"],
    ["the key doesn't open the file", { secret: true, file: true, wrongKey: true }, "WRONG_KEY"],
    [
      "the database is from a newer app",
      { secret: true, file: true, applied: [{ version: 99, name: "x", checksum: "0" }] },
      "TOO_NEW",
    ],
    [
      "a migration it ran was changed",
      {
        secret: true,
        file: true,
        applied: [{ version: 1, name: "local_meta", checksum: "edited" }],
      },
      "MIGRATION_CHANGED",
    ],
  ])("refuses when %s", async (_, options, expected) => {
    expect(await problem(fake(options))).toBe(expected);
  });

  it("rolls a failed migration back and closes the database (FAILED)", async () => {
    const native = fake({ failOn: "device_identity" });
    expect(await problem(native)).toBe("FAILED");
    expect(native.log).toContain("rollback");
    expect(native.log.at(-1)).toBe("close");
    expect(native.applied.map((row) => row.version)).toEqual([1]);
  });

  it("makes passphrases of 64 hex characters", () => {
    expect(newPassphrase((bytes) => bytes.fill(0x0f))).toBe("0f".repeat(32));
  });
});
