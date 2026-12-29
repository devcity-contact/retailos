// A locked register (REGA-07) against a stand-in server and the real encrypted database: refused with
// DEV-002 anywhere, it remembers the lock across a restart and signs nobody in, until the server
// issues it a token again. e2e/locked.spec.ts does it on screen.
import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { openRegisterDatabase, type Database } from "../db/database.js";
import type { KeyProtector } from "../db/key.js";
import { enroll } from "./enroll.js";
import { Heartbeat } from "./heartbeat.js";
import { DeviceLock } from "./lock.js";
import { DeviceServer } from "./server.js";
import { PinSignIn } from "./signin.js";

const protector: KeyProtector = {
  available: () => true,
  protect: (plain) => Buffer.from(plain),
  unprotect: (wrapped) => Buffer.from(wrapped),
};

const DEVICE = "0193f6c2-0000-7000-8000-0000000000d1";
const BRANCH = "0193f6c2-0000-7000-8000-0000000000b1";
const SACHINI = "0193f6c2-0000-7000-8000-000000000001";
const NOW = new Date("2026-12-29T09:00:00Z");

let dir: string;
let db: Database;
beforeEach(() => {
  dir = mkdtempSync(join(tmpdir(), "retailos-lock-"));
  db = openRegisterDatabase(dir, protector).db;
});
afterEach(() => {
  db.close();
  rmSync(dir, { recursive: true, force: true });
});

/** A stand-in server that refuses this device with DEV-002 while `locked`. */
async function register() {
  const state = { locked: false, calls: [] as string[] };
  const fetch = (async (url: string) => {
    state.calls.push(url);
    const json = (status: number, body: unknown) =>
      new Response(JSON.stringify(body), {
        status,
        headers: { "content-type": "application/json" },
      });
    if (url.endsWith("/api/v1/devices/enroll")) {
      return json(201, {
        deviceId: DEVICE,
        tenantId: "0193f6c2-0000-7000-8000-0000000000aa",
        registerId: "0193f6c2-0000-7000-8000-0000000000c1",
        registerCode: "R01",
        branchId: BRANCH,
        branchCode: "GAL01",
        nextReceiptSeq: 1,
      });
    }
    if (state.locked) return json(403, { code: "DEV-002", title: "This register can't be used" });
    if (url.endsWith("/token")) {
      return json(200, { accessToken: "device-token", expiresAt: "2026-12-29T09:10:00Z" });
    }
    if (url.endsWith("/sync/v1/heartbeat")) {
      return json(200, { minimumAppVersion: null, serverTime: NOW.toISOString(), commands: [] });
    }
    if (url.endsWith("/api/v1/auth/pin")) {
      return json(200, {
        accessToken: "sachini-token",
        expiresAt: "2026-12-29T09:10:00Z",
        userId: SACHINI,
        fullName: "Sachini Kumari",
      });
    }
    if (url.endsWith("/api/v1/me")) return json(200, { permissions: [] });
    if (url.endsWith("/api/v1/auth/pin/staff")) return json(200, []);
    return json(404, { code: "REQ-001" });
  }) as unknown as typeof globalThis.fetch;
  await enroll("K7QM3XZP9WTB", { db, api: "https://api.example.lk", appVersion: "1.0.0", fetch });

  const lock = new DeviceLock(
    () => db,
    () => NOW,
  );
  const device = new DeviceServer({
    db,
    api: "https://api.example.lk",
    appVersion: "1.0.0",
    fetch,
    now: () => NOW,
    onRefused: () => {
      lock.refused();
      signIns.signOut();
    },
    onAdmitted: () => lock.admitted(),
  });
  const signIns = new PinSignIn(
    () => device,
    () => BRANCH,
    () => lock.isLocked(),
  );
  const heartbeat = new Heartbeat({
    server: () => device,
    storage: () => Promise.resolve({ freeMb: 1000, databaseMb: 1 }),
    appVersion: "1.0.0",
    now: () => NOW,
  });
  return { state, lock, signIns, heartbeat };
}

describe("a locked register", () => {
  it("isn't locked until the server says so", async () => {
    const { lock, heartbeat } = await register();
    await heartbeat.beat();
    expect(lock.status()).toEqual({ locked: false });
  });

  it("is locked by the next heartbeat after the owner locks it, and signs the person out", async () => {
    const { state, lock, signIns, heartbeat } = await register();
    await heartbeat.beat();
    expect((await signIns.signIn(SACHINI, "4831")).ok).toBe(true);

    state.locked = true;
    // The cached token is still good locally: the heartbeat itself is refused.
    expect((await heartbeat.beat()).connection.state).toBe("DEVICE_LOCKED");
    expect(lock.status()).toEqual({ locked: true, since: NOW.toISOString() });
    expect(signIns.person()).toBeUndefined();
  });

  it("signs nobody in and lists no staff while locked, without asking the server", async () => {
    const { state, signIns, heartbeat } = await register();
    state.locked = true;
    await heartbeat.beat();
    const before = state.calls.length;

    expect(await signIns.staff()).toEqual({ ok: false, problem: "DEVICE_LOCKED" });
    expect(await signIns.signIn(SACHINI, "4831")).toEqual({ ok: false, problem: "DEVICE_LOCKED" });
    expect(state.calls).toHaveLength(before);
  });

  it("stays locked after a restart, offline too", async () => {
    const { state, heartbeat } = await register();
    state.locked = true;
    await heartbeat.beat();

    const again = new DeviceLock(() => db);
    expect(again.status()).toEqual({ locked: true, since: NOW.toISOString() });
  });

  it("keeps the time it was first refused", async () => {
    const { state, lock, heartbeat } = await register();
    state.locked = true;
    await heartbeat.beat();
    new DeviceLock(
      () => db,
      () => new Date("2026-12-30T09:00:00Z"),
    ).refused();
    expect(lock.status()).toEqual({ locked: true, since: NOW.toISOString() });
  });

  it("opens again once the server issues it a token", async () => {
    const { state, lock, signIns, heartbeat } = await register();
    state.locked = true;
    await heartbeat.beat();

    state.locked = false;
    expect((await heartbeat.beat()).connection.state).toBe("ONLINE");
    expect(lock.status()).toEqual({ locked: false });
    expect((await signIns.staff()).ok).toBe(true);
  });
});
