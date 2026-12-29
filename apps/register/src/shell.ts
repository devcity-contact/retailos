// What the Windows shell tells the register UI through `window.retailos` (REGA-01 to REGA-04): the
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
}

export type StaffResult =
  { ok: true; people: StaffMember[] } | { ok: false; problem: ServerProblem };

export type SignInResult =
  | { ok: true; person: SignedInPerson }
  | { ok: false; problem: SignInProblem; retryAfterSeconds?: number };

export interface Shell {
  info(): Promise<ShellInfo>;
  device(): Promise<DeviceStatus>;
  enroll(code: string): Promise<EnrollResult>;
  staff(): Promise<StaffResult>;
  signIn(userId: string, pin: string): Promise<SignInResult>;
  person(): Promise<SignedInPerson | null>;
  signOut(): Promise<void>;
}

export function shell(): Shell | undefined {
  return (globalThis as { retailos?: Shell }).retailos;
}
