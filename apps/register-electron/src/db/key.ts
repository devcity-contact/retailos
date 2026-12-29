// The local database's key (REGA-02): 32 random bytes, kept on disk only wrapped by Windows DPAPI
// for this Windows user (Electron's safeStorage), never in clear. Copied to another computer or read
// by another user, the key file can't be unwrapped, so the database can't be read.
// ../Doc/security.html#register-security.
import { randomBytes } from "node:crypto";
import { existsSync, readFileSync, renameSync, writeFileSync } from "node:fs";
import { DatabaseError } from "./problem.js";

/** Wraps and unwraps the key: safeStorage (DPAPI) in the app, a stand-in in tests. */
export interface KeyProtector {
  available(): boolean;
  protect(plain: Buffer): Buffer;
  unprotect(wrapped: Buffer): Buffer;
}

export const KEY_BYTES = 32;

/**
 * The database's key: unwrapped from `keyFile`, or made and saved there for a new database. A
 * database without its key file is never given a new key: that would hide the old data for good.
 */
export function databaseKey(
  keyFile: string,
  databaseFile: string,
  protector: KeyProtector,
  random: (size: number) => Buffer = randomBytes,
): Buffer {
  if (!protector.available()) {
    throw new DatabaseError("NOT_PROTECTED", "Windows can't protect the database key here");
  }
  if (existsSync(keyFile)) {
    let key: Buffer;
    try {
      key = protector.unprotect(readFileSync(keyFile));
    } catch (error) {
      throw new DatabaseError("KEY_UNREADABLE", "The database key can't be unwrapped", {
        cause: error,
      });
    }
    if (key.length !== KEY_BYTES) {
      throw new DatabaseError("KEY_UNREADABLE", "The database key has the wrong length");
    }
    return key;
  }
  if (existsSync(databaseFile)) {
    throw new DatabaseError("KEY_MISSING", "The database is here but its key isn't");
  }
  const key = random(KEY_BYTES);
  // Written whole or not at all: a half-written key file would lock the data away.
  const partial = `${keyFile}.new`;
  writeFileSync(partial, protector.protect(key), { mode: 0o600 });
  renameSync(partial, keyFile);
  return key;
}
