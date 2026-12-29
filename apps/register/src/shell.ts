// What the Windows shell tells the register UI through `window.retailos` (REGA-01 to REGA-07): the
// contract is apps/register-electron/src/bridge.ts; this is the part the UI reads. In a browser or on
// Android (no bridge yet) there is none.

export type DatabaseProblem =
  | "NOT_PROTECTED"
  | "KEY_MISSING"
  | "KEY_UNREADABLE"
  | "WRONG_KEY"
  | "TOO_NEW"
  | "MIGRATION_CHANGED"
  | "FAILED";

export interface ShellInfo {
  version: string;
  database: { ready: true; schemaVersion: number } | { ready: false; problem: DatabaseProblem };
}

export type EnrollProblem =
  | "CODE_FORMAT"
  | "CODE_INVALID"
  | "PLAN"
  | "RATE_LIMITED"
  | "APP_TOO_OLD"
  | "OFFLINE"
  | "ALREADY_ENROLLED"
  | "DATABASE"
  | "FAILED";

export interface Enrollment {
  deviceId: string;
  registerCode: string;
  branchCode: string;
}

export type DeviceStatus = ({ enrolled: true } & Enrollment) | { enrolled: false };

export type EnrollResult = { ok: true; device: Enrollment } | { ok: false; problem: EnrollProblem };

export type ServerProblem = "OFFLINE" | "DEVICE_LOCKED" | "APP_TOO_OLD" | "NOT_ENROLLED" | "FAILED";

export type SignInProblem =
  ServerProblem | "PIN_FORMAT" | "WRONG_PIN" | "LOCKED_OUT" | "NOT_AT_THIS_BRANCH";

export interface StaffMember {
  userId: string;
  fullName: string;
  roles: string[];
}

export interface SignedInPerson {
  userId: string;
  fullName: string;
  /** The permission keys they hold at this register's branch. */
  permissions: string[];
}

export type StaffResult =
  { ok: true; people: StaffMember[] } | { ok: false; problem: ServerProblem };

export type SignInResult =
  | { ok: true; person: SignedInPerson }
  | { ok: false; problem: SignInProblem; retryAfterSeconds?: number };

/** Whether the last heartbeat got through, or why not (REGA-05). */
export type ConnectionState = "CHECKING" | "ONLINE" | ServerProblem;

/** What the status screen (R-19) shows; times are ISO-8601. */
export interface RegisterStatus {
  connection: {
    state: ConnectionState;
    checkedAt: string | null;
    latencyMs: number | null;
    lastOnlineAt: string | null;
  };
  clockSkewMs: number | null;
  storage: { freeMb: number | null; databaseMb: number | null };
  app: { version: string; minimumVersion: string | null; belowMinimum: boolean };
}

/** This register's settings (R-20, REGA-06). */
export interface DeviceSettings {
  printer: {
    connection: "usb" | "network";
    address: string | null;
    port: number;
    paperWidth: 80 | 58;
    rasterScripts: boolean;
    drawerOnCash: boolean;
    copies: 1 | 2;
  };
  scanner: { suffix: "enter" | "tab" | "none"; prefix: string; beep: boolean };
  display: { theme: "light" | "dark" | "system"; language: "en" | "si" | "ta" };
}

export type SettingsProblem = "NOT_ALLOWED" | "INVALID" | "DATABASE";

export type SaveSettingsResult =
  { ok: true; settings: DeviceSettings } | { ok: false; problem: SettingsProblem };

/** Whether the server locked this register (REGA-07), and since when. */
export type LockStatus = { locked: true; since: string } | { locked: false };

export interface Shell {
  info(): Promise<ShellInfo>;
  device(): Promise<DeviceStatus>;
  enroll(code: string): Promise<EnrollResult>;
  staff(): Promise<StaffResult>;
  signIn(userId: string, pin: string): Promise<SignInResult>;
  person(): Promise<SignedInPerson | null>;
  signOut(): Promise<void>;
  status(): Promise<RegisterStatus>;
  testConnection(): Promise<RegisterStatus>;
  settings(): Promise<DeviceSettings>;
  saveSettings(settings: DeviceSettings): Promise<SaveSettingsResult>;
  lock(): Promise<LockStatus>;
  checkLock(): Promise<LockStatus>;
}

export function shell(): Shell | undefined {
  return (globalThis as { retailos?: Shell }).retailos;
}
