// What the Windows shell tells the register UI through `window.retailos` (REGA-01, REGA-02): the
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

export interface Shell {
  info(): Promise<ShellInfo>;
}

export function shell(): Shell | undefined {
  return (globalThis as { retailos?: Shell }).retailos;
}
