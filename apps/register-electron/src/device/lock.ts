// Whether this register is locked (REGA-07): the server refuses a locked, replaced or turned-off
// device with 403 DEV-002 on every call, and the register remembers that in its encrypted database
// (local_meta), so a restart or a lost connection doesn't open it. Only the server issuing it a
// device token again clears it. ../Doc/user-guide.html#register-locked.
import type { Database } from "better-sqlite3-multiple-ciphers";

const KEY = "device_locked_at";

/** Whether the register is locked, and since when (ISO-8601). */
export type LockStatus = { locked: true; since: string } | { locked: false };

export class DeviceLock {
  constructor(
    private readonly db: () => Database | undefined,
    private readonly now: () => Date = () => new Date(),
  ) {}

  status(): LockStatus {
    const row = this.db()?.prepare("select value from local_meta where key = ?").get(KEY) as
      { value: string } | undefined;
    return row ? { locked: true, since: row.value } : { locked: false };
  }

  isLocked(): boolean {
    return this.status().locked;
  }

  /** The server refused this device: locked from now, or since it first did. */
  refused(): void {
    this.db()
      ?.prepare("insert into local_meta (key, value) values (?, ?) on conflict (key) do nothing")
      .run(KEY, this.now().toISOString());
  }

  /** The server issued it a token again: not locked. */
  admitted(): void {
    this.db()?.prepare("delete from local_meta where key = ?").run(KEY);
  }
}
