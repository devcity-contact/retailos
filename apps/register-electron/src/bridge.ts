// What the register UI may ask the Windows shell (REGA-01): the typed IPC allowlist. The preload
// exposes exactly these functions as `window.retailos`; the main process answers exactly these
// channels, and only from the register's own page (../Doc/security.html#register-security).
// Later tasks add theirs here, e.g. PIN sign-in (REGA-04). The database and the device's key stay
// in the main process: the page learns only whether they're there.

import type { DatabaseProblem } from "./db/problem.js";
import type { DeviceStatus, EnrollResult } from "./device/enroll.js";

export type { DeviceStatus, EnrollProblem, EnrollResult, Enrollment } from "./device/enroll.js";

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
  /** Whether this register is enrolled, and as which (REGA-03). */
  device(): Promise<DeviceStatus>;
  /** Enrolls this register with a one-time code from the back office (R-01, REGA-03). */
  enroll(code: string): Promise<EnrollResult>;
}

/** The IPC channel of each bridge function. Nothing else reaches the main process. */
export const CHANNELS = {
  info: "app:info",
  device: "device:status",
  enroll: "device:enroll",
} as const satisfies Record<keyof Bridge, string>;

export type Channel = (typeof CHANNELS)[keyof typeof CHANNELS];
