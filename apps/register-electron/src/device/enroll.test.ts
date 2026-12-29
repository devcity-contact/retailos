// Enrolling with a code (REGA-03), against a stand-in for POST /api/v1/devices/enroll and the real
// encrypted database. e2e/setup.spec.ts does it through the screen.
import { createPrivateKey, createPublicKey, sign, verify } from "node:crypto";
import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { openRegisterDatabase, type Database } from "../db/database.js";
import type { KeyProtector } from "../db/key.js";
import { codeOf, deviceStatus, enroll } from "./enroll.js";

const protector: KeyProtector = {
  available: () => true,
  protect: (plain) => Buffer.from(plain),
  unprotect: (wrapped) => Buffer.from(wrapped),
};

const ENROLLED = {
  deviceId: "0193f6c2-0000-7000-8000-0000000000d1",
  tenantId: "0193f6c2-0000-7000-8000-0000000000aa",
  registerId: "0193f6c2-0000-7000-8000-0000000000c1",
  registerCode: "R01",
  branchId: "0193f6c2-0000-7000-8000-0000000000b1",
  branchCode: "GAL01",
  nextReceiptSeq: 41,
};

interface Sent {
  url: string;
  headers: Record<string, string>;
  body: { code: string; publicKey: string; platform: string; appVersion: string };
}

/** A server that answers with `status` and `body`, and remembers what it was sent. */
function server(status: number, body: unknown) {
  const sent: Sent[] = [];
  const fetch = (async (url: string, init: RequestInit) => {
    sent.push({
      url,
      headers: init.headers as Record<string, string>,
      body: JSON.parse(String(init.body)) as Sent["body"],
    });
    return new Response(JSON.stringify(body), {
      status,
      headers: { "content-type": "application/json" },
    });
  }) as unknown as typeof globalThis.fetch;
  return { fetch, sent };
}

let dir: string;
let db: Database;
beforeEach(() => {
  dir = mkdtempSync(join(tmpdir(), "retailos-enroll-"));
  db = openRegisterDatabase(dir, protector).db;
});
afterEach(() => {
  db.close();
  rmSync(dir, { recursive: true, force: true });
});

const deps = (fetch: typeof globalThis.fetch) => ({
  db,
  api: "https://api.example.lk",
  appVersion: "1.0.0",
  fetch,
});

describe("the code", () => {
  it("is read as the server reads it", () => {
    expect(codeOf("k7qm-3xzp-9wtb")).toBe("K7QM3XZP9WTB");
    expect(codeOf(" K7QM 3XZP 9WTB ")).toBe("K7QM3XZP9WTB");
  });

  it("must have 12 letters and digits", () => {
    expect(codeOf("K7QM-3XZP")).toBeNull();
    expect(codeOf("K7QM-3XZP-9WT!")).toBeNull();
    expect(codeOf(42)).toBeNull();
    expect(codeOf("K".repeat(100))).toBeNull();
  });
});

describe("enrolling", () => {
  it("sends the code and a new P-256 public key, and keeps the private one here", async () => {
    const api = server(201, ENROLLED);
    const result = await enroll("k7qm-3xzp-9wtb", deps(api.fetch));

    expect(result).toEqual({
      ok: true,
      device: { deviceId: ENROLLED.deviceId, registerCode: "R01", branchCode: "GAL01" },
    });
    const [request] = api.sent;
    expect(request?.url).toBe("https://api.example.lk/api/v1/devices/enroll");
    expect(request?.headers["x-app-version"]).toBe("1.0.0");
    expect(request?.body).toMatchObject({
      code: "K7QM3XZP9WTB",
      platform: "WINDOWS",
      appVersion: "1.0.0",
    });

    const row = db
      .prepare("select private_key, public_key, register_id from device_identity")
      .get() as { private_key: Buffer; public_key: string; register_id: string };
    expect(row.public_key).toBe(request?.body.publicKey);
    expect(JSON.stringify(api.sent)).not.toContain(row.private_key.toString("base64"));
    // The pair belongs together: what the private key signs, the sent public key verifies.
    const privateKey = createPrivateKey({ key: row.private_key, format: "der", type: "pkcs8" });
    const publicKey = createPublicKey({
      key: Buffer.from(row.public_key, "base64"),
      format: "der",
      type: "spki",
    });
    expect(publicKey.asymmetricKeyDetails?.namedCurve).toBe("prime256v1");
    const signature = sign("sha256", Buffer.from("test"), privateKey);
    expect(verify("sha256", Buffer.from("test"), publicKey, signature)).toBe(true);

    expect(db.prepare("select register_id, next_seq from receipt_sequence").get()).toEqual({
      register_id: ENROLLED.registerId,
      next_seq: 41,
    });
    expect(deviceStatus(db)).toEqual({
      enrolled: true,
      deviceId: ENROLLED.deviceId,
      registerCode: "R01",
      branchCode: "GAL01",
    });
  });

  it("happens once: an enrolled register refuses another code", async () => {
    await enroll("K7QM3XZP9WTB", deps(server(201, ENROLLED).fetch));
    const again = server(201, ENROLLED);
    expect(await enroll("AAAA-BBBB-CCCC", deps(again.fetch))).toEqual({
      ok: false,
      problem: "ALREADY_ENROLLED",
    });
    expect(again.sent).toHaveLength(0);
  });

  it("checks the code's shape before calling the server", async () => {
    const api = server(201, ENROLLED);
    expect(await enroll("K7QM-3XZP", deps(api.fetch))).toEqual({
      ok: false,
      problem: "CODE_FORMAT",
    });
    expect(api.sent).toHaveLength(0);
  });

  it.each([
    [400, "DEV-001", "CODE_INVALID"],
    [403, "PLAN-001", "PLAN"],
    [429, "REQ-008", "RATE_LIMITED"],
    [426, "DEV-004", "APP_TOO_OLD"],
  ])("says why the server refused it: %i %s", async (status, code, problem) => {
    const api = server(status, { title: "Refused", status, code });
    expect(await enroll("K7QM3XZP9WTB", deps(api.fetch))).toEqual({ ok: false, problem });
    expect(deviceStatus(db)).toEqual({ enrolled: false });
  });

  it("treats no answer, or a server error, as being offline", async () => {
    const down = (async () => {
      throw new TypeError("fetch failed");
    }) as unknown as typeof globalThis.fetch;
    expect(await enroll("K7QM3XZP9WTB", deps(down))).toEqual({ ok: false, problem: "OFFLINE" });
    expect(await enroll("K7QM3XZP9WTB", deps(server(502, "Bad gateway").fetch))).toEqual({
      ok: false,
      problem: "OFFLINE",
    });
  });

  it("keeps nothing from an answer it doesn't understand", async () => {
    const api = server(201, { ...ENROLLED, deviceId: "not a uuid" });
    expect(await enroll("K7QM3XZP9WTB", deps(api.fetch))).toEqual({
      ok: false,
      problem: "FAILED",
    });
    expect(deviceStatus(db)).toEqual({ enrolled: false });
  });

  it("needs the local database", async () => {
    expect(
      await enroll("K7QM3XZP9WTB", { ...deps(server(201, ENROLLED).fetch), db: undefined }),
    ).toEqual({ ok: false, problem: "DATABASE" });
  });
});
