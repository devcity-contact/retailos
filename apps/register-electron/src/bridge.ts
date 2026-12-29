// What the register UI may ask the Windows shell (REGA-01): the typed IPC allowlist. The preload
// exposes exactly these functions as `window.retailos`; the main process answers exactly these
// channels, and only from the register's own page (../Doc/security.html#register-security).
// Later tasks add theirs here: enrollment (REGA-03), devices. The database stays in the main
// process; the page only learns whether it opened.

import type { DatabaseProblem } from "./db/problem.js";

/** Whether the encrypted local database (REGA-02) opened, and at which schema version. */
export type DatabaseStatus =
  { ready: true; schemaVersion: number } | { ready: false; problem: DatabaseProblem };

/** The shell's version and platform, e.g. for the status screen (R-19) and support. */
export interface AppInfo {
  version: string;
  platform: string;
  /** false when started from the repository (`pnpm --filter register-electron dev`). */
  packaged: boolean;
  database: DatabaseStatus;
}

/** `window.retailos` in the register UI. Every member is a function that returns a promise. */
export interface Bridge {
  info(): Promise<AppInfo>;
}

/** The IPC channel of each bridge function. Nothing else reaches the main process. */
export const CHANNELS = {
  info: "app:info",
} as const satisfies Record<keyof Bridge, string>;

export type Channel = (typeof CHANNELS)[keyof typeof CHANNELS];
