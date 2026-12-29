// What the Windows shell tells the register UI through `window.retailos` (REGA-01 to REGA-03): the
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

export interface Shell {
  info(): Promise<ShellInfo>;
  device(): Promise<DeviceStatus>;
  enroll(code: string): Promise<EnrollResult>;
}

export function shell(): Shell | undefined {
  return (globalThis as { retailos?: Shell }).retailos;
}
