// The register's calls as itself and PIN sign-in (REGA-04), against a stand-in server and the real
// encrypted database, enrolled as REGA-03 does. e2e/signin.spec.ts does it through the screen.
import { createPublicKey, verify } from "node:crypto";
import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { openRegisterDatabase, type Database } from "../db/database.js";
import type { KeyProtector } from "../db/key.js";
import { enroll } from "./enroll.js";
import { DeviceServer } from "./server.js";
import { PinSignIn } from "./signin.js";

const protector: KeyProtector = {
  available: () => true,
  protect: (plain) => Buffer.from(plain),
  unprotect: (wrapped) => Buffer.from(wrapped),
};

const DEVICE = "0193f6c2-0000-7000-8000-0000000000d1";
const TENANT = "0193f6c2-0000-7000-8000-0000000000aa";
const SACHINI = "0193f6c2-0000-7000-8000-000000000001";
const NOW = new Date("2026-12-29T09:00:00Z");
const BRANCH = "0193f6c2-0000-7000-8000-0000000000b1";
const OTHER_BRANCH = "0193f6c2-0000-7000-8000-0000000000b2";

interface Call {
  method: string;
  url: string;
  headers: Record<string, string>;
  body?: unknown;
}

type Handler = (call: Call) => { status: number; body?: unknown; headers?: Record<string, string> };
type Answer = ReturnType<Handler>;

/** A stand-in server: enroll answers as DEVC-03 does; the rest as `handle` says. */
function server(handle: Handler) {
  const calls: Call[] = [];
  const fetch = (async (url: string, init: RequestInit) => {
    const call: Call = {
      method: init.method ?? "GET",
      url,
      headers: init.headers as Record<string, string>,
      ...(init.body ? { body: JSON.parse(String(init.body)) } : {}),
    };
    calls.push(call);
    const answer = url.endsWith("/api/v1/devices/enroll")
      ? {
          status: 201,
          body: {
            deviceId: DEVICE,
            tenantId: TENANT,
            registerId: "0193f6c2-0000-7000-8000-0000000000c1",
            registerCode: "R01",
            branchId: "0193f6c2-0000-7000-8000-0000000000b1",
            branchCode: "GAL01",
            nextReceiptSeq: 1,
          },
        }
      : handle(call);
    return new Response(answer.body === undefined ? null : JSON.stringify(answer.body), {
      status: answer.status,
      headers: { "content-type": "application/json", ...answer.headers },
    });
  }) as unknown as typeof globalThis.fetch;
  return { fetch, calls };
}

const TOKEN = { accessToken: "device-token", expiresAt: "2026-12-29T09:10:00Z" };

/** Answers the token call; the rest as `rest` says. */
const withToken =
  (rest: Handler): Handler =>
  (call) =>
    call.url.endsWith(`/api/v1/devices/${DEVICE}/token`)
      ? { status: 200, body: TOKEN }
      : rest(call);

let dir: string;
let db: Database;
beforeEach(() => {
  dir = mkdtempSync(join(tmpdir(), "retailos-signin-"));
  db = openRegisterDatabase(dir, protector).db;
});
afterEach(() => {
  db.close();
  rmSync(dir, { recursive: true, force: true });
});

async function enrolled(handle: Handler) {
  const api = server(handle);
  await enroll("K7QM3XZP9WTB", {
    db,
    api: "https://api.example.lk",
    appVersion: "1.0.0",
    fetch: api.fetch,
  });
  const device = new DeviceServer({
    db,
    api: "https://api.example.lk",
    appVersion: "1.0.0",
    fetch: api.fetch,
    now: () => NOW,
  });
  return {
    api,
    device,
    signIns: new PinSignIn(
      () => device,
      () => BRANCH,
    ),
  };
}

describe("the device token", () => {
  it("is signed for with the enrolled key: ES256, this device and shop, one minute", async () => {
    const { api, device } = await enrolled(withToken(() => ({ status: 404 })));
    await device.deviceToken();

    const call = api.calls.find((c) => c.url.endsWith("/token"));
    const jwt = (call?.body as { assertion: string }).assertion;
    const [header, claims, signature] = jwt.split(".") as [string, string, string];
    expect(JSON.parse(Buffer.from(header, "base64url").toString())).toEqual({
      alg: "ES256",
      typ: "JWT",
    });
    const body = JSON.parse(Buffer.from(claims, "base64url").toString()) as Record<string, unknown>;
    expect(body).toMatchObject({ iss: DEVICE, tid: TENANT, aud: "retailos" });
    expect(Number(body["exp"]) - Number(body["iat"])).toBe(60);
    expect(body["jti"]).toMatch(/^[0-9a-f-]{36}$/);

    const enrolledKey = (api.calls[0]?.body as { publicKey: string }).publicKey;
    const publicKey = createPublicKey({
      key: Buffer.from(enrolledKey, "base64"),
      format: "der",
      type: "spki",
    });
    expect(
      verify(
        "sha256",
        Buffer.from(`${header}.${claims}`),
        { key: publicKey, dsaEncoding: "ieee-p1363" },
        Buffer.from(signature, "base64url"),
      ),
    ).toBe(true);
  });

  it("is kept until a minute before it runs out", async () => {
    const { api, device } = await enrolled(withToken(() => ({ status: 404 })));
    await device.deviceToken();
    await device.deviceToken();
    expect(api.calls.filter((c) => c.url.endsWith("/token"))).toHaveLength(1);
  });

  it("isn't given to a locked device", async () => {
    const { device } = await enrolled(() => ({ status: 403, body: { code: "DEV-002" } }));
    await expect(device.deviceToken()).rejects.toMatchObject({ problem: "DEVICE_LOCKED" });
  });
});

describe("staff", () => {
  it("are listed as the register, with its token and device id", async () => {
    const people = [{ userId: SACHINI, fullName: "Sachini Kumari", roles: ["Cashier"] }];
    const { api, signIns } = await enrolled(withToken(() => ({ status: 200, body: people })));

    expect(await signIns.staff()).toEqual({ ok: true, people });
    const call = api.calls.at(-1);
    expect(call?.url).toBe("https://api.example.lk/api/v1/auth/pin/staff");
    expect(call?.headers).toMatchObject({
      authorization: "Bearer device-token",
      "x-device-id": DEVICE,
      "x-app-version": "1.0.0",
    });
  });

  it("can't be listed offline", async () => {
    const { signIns } = await enrolled(withToken(() => ({ status: 503 })));
    expect(await signIns.staff()).toEqual({ ok: false, problem: "OFFLINE" });
  });

  it("need an enrolled register", async () => {
    expect(
      await new PinSignIn(
        () => undefined,
        () => undefined,
      ).staff(),
    ).toEqual({
      ok: false,
      problem: "NOT_ENROLLED",
    });
  });
});

describe("signing in with a PIN", () => {
  const ok = {
    accessToken: "sachini-token",
    expiresAt: "2026-12-29T09:10:00Z",
    userId: SACHINI,
    fullName: "Sachini Kumari",
  };

  /** The PIN answers ok; /me as `me` says, by default a cashier here and a manager elsewhere. */
  const answers =
    (me: Answer = { status: 200, body: { permissions: HERE_AND_THERE } }): Handler =>
    (call) =>
      call.url.endsWith("/api/v1/me") ? me : { status: 200, body: ok };
  const HERE_AND_THERE = [
    { permission: "sale.create", allBranches: false, branchIds: [BRANCH] },
    { permission: "device.manage", allBranches: false, branchIds: [OTHER_BRANCH] },
    { permission: "shift.open_close", allBranches: true, branchIds: [] },
  ];
  const SACHINI_HERE = {
    userId: SACHINI,
    fullName: "Sachini Kumari",
    permissions: ["sale.create", "shift.open_close"],
  };

  it("sends the PIN as the register, and keeps the person's token out of the answer", async () => {
    const { api, signIns } = await enrolled(withToken(answers()));

    const result = await signIns.signIn(SACHINI, "4831");
    expect(result).toEqual({ ok: true, person: SACHINI_HERE });
    expect(JSON.stringify(result)).not.toContain("sachini-token");
    expect(api.calls.find((c) => c.url.endsWith("/api/v1/auth/pin"))).toMatchObject({
      method: "POST",
      body: { userId: SACHINI, pin: "4831" },
    });
    expect(signIns.person()).toEqual(SACHINI_HERE);

    signIns.signOut();
    expect(signIns.person()).toBeUndefined();
  });

  it("reads their permissions with their own token, and keeps those held at this branch", async () => {
    const { api, signIns } = await enrolled(withToken(answers()));
    await signIns.signIn(SACHINI, "4831");

    expect(api.calls.at(-1)).toMatchObject({
      method: "GET",
      url: "https://api.example.lk/api/v1/me",
      headers: { authorization: "Bearer sachini-token", "x-device-id": DEVICE },
    });
    expect(signIns.holds("sale.create")).toEqual(SACHINI_HERE);
    // device.manage is theirs at another branch only.
    expect(signIns.holds("device.manage")).toBeUndefined();
  });

  it("isn't signed in when their permissions can't be read", async () => {
    const { signIns } = await enrolled(withToken(answers({ status: 500 })));
    expect(await signIns.signIn(SACHINI, "4831")).toEqual({ ok: false, problem: "OFFLINE" });
    expect(signIns.person()).toBeUndefined();

    const odd = await enrolled(withToken(answers({ status: 200, body: { permissions: "all" } })));
    expect(await odd.signIns.signIn(SACHINI, "4831")).toEqual({ ok: false, problem: "FAILED" });
  });

  it("checks the PIN's shape and the person first", async () => {
    const { api, signIns } = await enrolled(withToken(() => ({ status: 200, body: ok })));
    const before = api.calls.length;
    expect(await signIns.signIn(SACHINI, "12")).toEqual({ ok: false, problem: "PIN_FORMAT" });
    expect(await signIns.signIn(SACHINI, "12ab")).toEqual({ ok: false, problem: "PIN_FORMAT" });
    expect(await signIns.signIn("someone", "4831")).toEqual({ ok: false, problem: "PIN_FORMAT" });
    expect(api.calls).toHaveLength(before);
  });

  it.each([
    [401, "AUTH-010", "WRONG_PIN"],
    [403, "AUTH-014", "NOT_AT_THIS_BRANCH"],
    [403, "DEV-002", "DEVICE_LOCKED"],
    [426, "DEV-004", "APP_TOO_OLD"],
  ])("says why it was refused: %i %s", async (status, code, problem) => {
    const { signIns } = await enrolled(withToken(() => ({ status, body: { code } })));
    expect(await signIns.signIn(SACHINI, "4831")).toEqual({ ok: false, problem });
    expect(signIns.person()).toBeUndefined();
  });

  it("says how long the register waits after five wrong PINs", async () => {
    const { signIns } = await enrolled(
      withToken(() => ({
        status: 429,
        body: { code: "REQ-008" },
        headers: { "retry-after": "300" },
      })),
    );
    expect(await signIns.signIn(SACHINI, "4831")).toEqual({
      ok: false,
      problem: "LOCKED_OUT",
      retryAfterSeconds: 300,
    });
  });
});
