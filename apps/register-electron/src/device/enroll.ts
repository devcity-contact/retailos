// Enrolling this register with a one-time code (REGA-03, R-01): a new EC P-256 key pair, the public
// half sent with the code to POST /api/v1/devices/enroll (DEVC-03), and the answer kept with the
// private half in the encrypted local database. The call is made here, in the main process: the page
// never sees the key, and sends only the code. ../Doc/offline-sync.html#bootstrap.
import { generateKeyPairSync } from "node:crypto";
import type { Database } from "better-sqlite3-multiple-ciphers";
import { z } from "zod";

/** Why an enrollment didn't happen; the register UI says what to do for each. */
export type EnrollProblem =
  /** Not the shape of a code (12 letters and digits, e.g. K7QM-3XZP-9WTB). */
  | "CODE_FORMAT"
  /** The server refused it: unknown, used, expired, or its register deactivated (DEV-001). */
  | "CODE_INVALID"
  /** The shop's plan has no Windows registers (Lite, PLAN-001). */
  | "PLAN"
  /** Too many tries: wait a little (REQ-008). */
  | "RATE_LIMITED"
  /** This app is older than the server supports (DEV-004). */
  | "APP_TOO_OLD"
  /** No answer from the server: no internet, or the server is away. */
  | "OFFLINE"
  /** This register is enrolled already. */
  | "ALREADY_ENROLLED"
  /** The local database isn't open (REGA-02). */
  | "DATABASE"
  | "FAILED";

/** Which register this device is, once enrolled. */
export interface Enrollment {
  deviceId: string;
  registerCode: string;
  branchCode: string;
}

export type DeviceStatus = ({ enrolled: true } & Enrollment) | { enrolled: false };
export type EnrollResult = { ok: true; device: Enrollment } | { ok: false; problem: EnrollProblem };

/** The code as the server reads it: letters and digits, upper case, dashes and spaces left out. */
export function codeOf(typed: unknown): string | null {
  if (typeof typed !== "string" || typed.length > 40) return null;
  const code = typed.replace(/[\s-]/g, "").toUpperCase();
  return /^[A-Z0-9]{12}$/.test(code) ? code : null;
}

const enrolled = z.object({
  deviceId: z.uuid(),
  tenantId: z.uuid(),
  registerId: z.uuid(),
  registerCode: z.string().min(1).max(20),
  branchId: z.uuid(),
  branchCode: z.string().min(1).max(20),
  nextReceiptSeq: z.number().int().min(1),
});

const PROBLEMS: Record<string, EnrollProblem> = {
  "DEV-001": "CODE_INVALID",
  "PLAN-001": "PLAN",
  "REQ-008": "RATE_LIMITED",
  "DEV-004": "APP_TOO_OLD",
};

export interface EnrollDeps {
  db: Database | undefined;
  /** The server's origin, e.g. https://api.retailos.lk. */
  api: string;
  appVersion: string;
  fetch?: typeof fetch;
  now?: () => Date;
}

export function deviceStatus(db: Database | undefined): DeviceStatus {
  const row = db
    ?.prepare("select device_id, register_code, branch_code from device_identity where id = 1")
    .get() as { device_id: string; register_code: string; branch_code: string } | undefined;
  return row
    ? {
        enrolled: true,
        deviceId: row.device_id,
        registerCode: row.register_code,
        branchCode: row.branch_code,
      }
    : { enrolled: false };
}

/** This register's branch id from enrollment, for what a person may do here (REGA-06). */
export function enrolledBranch(db: Database | undefined): string | undefined {
  const row = db?.prepare("select branch_id from device_identity where id = 1").get() as
    { branch_id: string } | undefined;
  return row?.branch_id;
}

export async function enroll(typed: unknown, deps: EnrollDeps): Promise<EnrollResult> {
  const { db, api, appVersion, fetch: send = fetch, now = () => new Date() } = deps;
  const code = codeOf(typed);
  if (!code) return { ok: false, problem: "CODE_FORMAT" };
  if (!db) return { ok: false, problem: "DATABASE" };
  if (deviceStatus(db).enrolled) return { ok: false, problem: "ALREADY_ENROLLED" };

  const keys = generateKeyPairSync("ec", { namedCurve: "P-256" });
  const publicKey = keys.publicKey.export({ type: "spki", format: "der" }).toString("base64");

  let response: Response;
  try {
    response = await send(`${api}/api/v1/devices/enroll`, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        accept: "application/json",
        "x-app-version": appVersion,
      },
      body: JSON.stringify({ code, publicKey, platform: "WINDOWS", appVersion }),
      signal: AbortSignal.timeout(20_000),
    });
  } catch {
    return { ok: false, problem: "OFFLINE" };
  }
  if (response.status !== 201) {
    const problem = (await response.json().catch(() => null)) as { code?: unknown } | null;
    const known = typeof problem?.code === "string" ? PROBLEMS[problem.code] : undefined;
    if (known) return { ok: false, problem: known };
    return { ok: false, problem: response.status >= 500 ? "OFFLINE" : "FAILED" };
  }
  const answer = enrolled.safeParse(await response.json().catch(() => null));
  if (!answer.success) return { ok: false, problem: "FAILED" };
  const device = answer.data;

  const privateKey = keys.privateKey.export({ type: "pkcs8", format: "der" });
  try {
    db.transaction(() => {
      db.prepare(
        `insert into device_identity (id, device_id, tenant_id, register_id, register_code,
           branch_id, branch_code, private_key, public_key, enrolled_at)
         values (1, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
      ).run(
        device.deviceId,
        device.tenantId,
        device.registerId,
        device.registerCode,
        device.branchId,
        device.branchCode,
        privateKey,
        publicKey,
        now().toISOString(),
      );
      db.prepare("insert into receipt_sequence (register_id, next_seq) values (?, ?)").run(
        device.registerId,
        device.nextReceiptSeq,
      );
    })();
  } finally {
    privateKey.fill(0);
  }
  return {
    ok: true,
    device: {
      deviceId: device.deviceId,
      registerCode: device.registerCode,
      branchCode: device.branchCode,
    },
  };
}
