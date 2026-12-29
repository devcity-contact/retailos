// What the register UI may ask the Windows shell (REGA-01): the typed IPC allowlist. The preload
// exposes exactly these functions as `window.retailos`; the main process answers exactly these
// channels, and only from the register's own page (../Doc/security.html#register-security).
// Later tasks add theirs here. The database and the device's key stay
// in the main process: the page learns only whether they're there.

import type { DatabaseProblem } from "./db/problem.js";
import type { DeviceStatus, EnrollResult } from "./device/enroll.js";
import type { RegisterStatus } from "./device/heartbeat.js";
import type { LockStatus } from "./device/lock.js";
import type { DeviceSettings, SaveSettingsResult } from "./device/settings.js";
import type { SignInResult, SignedInPerson, StaffResult } from "./device/signin.js";

export type { DeviceStatus, EnrollProblem, EnrollResult, Enrollment } from "./device/enroll.js";
export type { ConnectionState, RegisterStatus, Storage } from "./device/heartbeat.js";
export type { LockStatus } from "./device/lock.js";
export type { DeviceSettings, SaveSettingsResult, SettingsProblem } from "./device/settings.js";
export type {
  SignInProblem,
  SignInResult,
  SignedInPerson,
  StaffMember,
  StaffResult,
} from "./device/signin.js";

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
  /** Who can sign in with a PIN on this register, online (R-02, REGA-04). */
  staff(): Promise<StaffResult>;
  /** Signs someone in with their PIN; their token stays in the main process. */
  signIn(userId: string, pin: string): Promise<SignInResult>;
  /** Who is signed in now, or null. */
  person(): Promise<SignedInPerson | null>;
  signOut(): Promise<void>;
  /** What the last heartbeat learned, for the status screen (R-19, REGA-05). */
  status(): Promise<RegisterStatus>;
  /** Sends a heartbeat now and answers with what it learned. */
  testConnection(): Promise<RegisterStatus>;
  /** This register's device settings (R-20, REGA-06); anyone may read them. */
  settings(): Promise<DeviceSettings>;
  /** Saves them, if the person signed in holds device.manage here. Audited. */
  saveSettings(settings: DeviceSettings): Promise<SaveSettingsResult>;
  /** Whether the server locked this register, as last heard (REGA-07). */
  lock(): Promise<LockStatus>;
  /** Asks the server now (a heartbeat), and answers whether it is still locked. */
  checkLock(): Promise<LockStatus>;
}

/** The IPC channel of each bridge function. Nothing else reaches the main process. */
export const CHANNELS = {
  info: "app:info",
  device: "device:status",
  enroll: "device:enroll",
  staff: "signin:staff",
  signIn: "signin:pin",
  person: "signin:person",
  signOut: "signin:out",
  status: "status:get",
  testConnection: "status:test",
  settings: "settings:get",
  saveSettings: "settings:save",
  lock: "lock:get",
  checkLock: "lock:check",
} as const satisfies Record<keyof Bridge, string>;

export type Channel = (typeof CHANNELS)[keyof typeof CHANNELS];
