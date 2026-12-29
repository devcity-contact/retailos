// The heartbeat and what the status screen learns from it (REGA-05), against a stand-in server and
// the real encrypted database, enrolled as REGA-03 does. e2e/status.spec.ts does it through the screen.
import { mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { openRegisterDatabase, type Database } from "../db/database.js";
import type { KeyProtector } from "../db/key.js";
import { enroll } from "./enroll.js";
import { Heartbeat, storageOf, type Storage } from "./heartbeat.js";
import { DeviceServer } from "./server.js";
import { compareVersions } from "./version.js";

const protector: KeyProtector = {
  available: () => true,
  protect: (plain) => Buffer.from(plain),
  unprotect: (wrapped) => Buffer.from(wrapped),
};

const DEVICE = "0193f6c2-0000-7000-8000-0000000000d1";
const NOW = new Date("2026-12-29T09:00:00Z");
const DISK: Storage = { freeMb: 42_600, databaseMb: 1.5 };

interface Call {
  url: string;
  headers: Record<string, string>;
  body?: unknown;
}

type Handler = (call: Call) => { status: number; body?: unknown } | "offline";

/** A stand-in server: enroll and the token answer as the server does; the heartbeat as `beat` says. */
function server(beat: Handler) {
  const calls: Call[] = [];
  const fetch = (async (url: string, init: RequestInit) => {
    const call: Call = {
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
            tenantId: "0193f6c2-0000-7000-8000-0000000000aa",
            registerId: "0193f6c2-0000-7000-8000-0000000000c1",
            registerCode: "R01",
            branchId: "0193f6c2-0000-7000-8000-0000000000b1",
            branchCode: "GAL01",
            nextReceiptSeq: 1,
          },
        }
      : url.endsWith("/token")
        ? { status: 200, body: { accessToken: "device-token", expiresAt: "2026-12-29T09:10:00Z" } }
        : beat(call);
    if (answer === "offline") throw new TypeError("fetch failed");
    return new Response(answer.body === undefined ? null : JSON.stringify(answer.body), {
      status: answer.status,
      headers: { "content-type": "application/json" },
    });
  }) as unknown as typeof globalThis.fetch;
  return { fetch, calls };
}

let dir: string;
let db: Database;
beforeEach(() => {
  dir = mkdtempSync(join(tmpdir(), "retailos-heartbeat-"));
  db = openRegisterDatabase(dir, protector).db;
});
afterEach(() => {
  db.close();
  rmSync(dir, { recursive: true, force: true });
  vi.useRealTimers();
});

/** An enrolled register's heartbeat; each call "takes" 40 ms. */
async function enrolled(beat: Handler, appVersion = "1.6.0") {
  const api = server(beat);
  await enroll("K7QM3XZP9WTB", { db, api: "https://api.example.lk", appVersion, fetch: api.fetch });
  const device = new DeviceServer({
    db,
    api: "https://api.example.lk",
    appVersion,
    fetch: api.fetch,
    now: () => NOW,
  });
  let ms = 0;
  const heartbeat = new Heartbeat({
    server: () => device,
    storage: () => Promise.resolve(DISK),
    appVersion,
    now: () => NOW,
    elapsed: () => (ms += 20),
  });
  return { api, heartbeat };
}

const answer = (serverTime: string, minimumAppVersion: string | null = null) => ({
  status: 200,
  body: { minimumAppVersion, serverTime, commands: [] },
});

describe("the heartbeat", () => {
  it("reports counts, free disk and its clock as the register, and comes back online", async () => {
    const { api, heartbeat } = await enrolled(() => answer("2026-12-29T09:00:00.020Z"));

    const status = await heartbeat.beat();

    const call = api.calls.find((c) => c.url.endsWith("/sync/v1/heartbeat"));
    expect(call?.headers).toMatchObject({
      authorization: "Bearer device-token",
      "x-device-id": DEVICE,
      "x-app-version": "1.6.0",
    });
    expect(call?.body).toEqual({
      queueDepth: 0,
      blockedItems: 0,
      freeDiskMb: 42_600,
      sentAt: "2026-12-29T09:00:00.000Z",
    });
    expect(status.connection).toEqual({
      state: "ONLINE",
      checkedAt: NOW.toISOString(),
      latencyMs: 20,
      lastOnlineAt: NOW.toISOString(),
    });
    expect(status.storage).toEqual(DISK);
  });

  it("measures the clock against the server's, halfway through the call", async () => {
    // Sent at 09:00:00.000 by this clock; the server read 08:57:00.010, 20 ms call: 3 minutes ahead.
    const { heartbeat } = await enrolled(() => answer("2026-12-29T08:57:00.010Z"));
    expect((await heartbeat.beat()).clockSkewMs).toBe(180_000);
  });

  it("says when the app is below the server's minimum version", async () => {
    const { heartbeat } = await enrolled(() => answer(NOW.toISOString(), "1.7.0"));
    expect((await heartbeat.beat()).app).toEqual({
      version: "1.6.0",
      minimumVersion: "1.7.0",
      belowMinimum: true,
    });
  });

  it("is up to date at the minimum", async () => {
    const at = await enrolled(() => answer(NOW.toISOString(), "1.6.0"));
    expect((await at.heartbeat.beat()).app.belowMinimum).toBe(false);
  });

  it("goes offline with no answer, and keeps when it was last online", async () => {
    let up = true;
    const { heartbeat } = await enrolled(() => (up ? answer(NOW.toISOString()) : "offline"));
    await heartbeat.beat();
    up = false;

    const status = await heartbeat.beat();
    expect(status.connection.state).toBe("OFFLINE");
    expect(status.connection.latencyMs).toBeNull();
    expect(status.connection.lastOnlineAt).toBe(NOW.toISOString());
  });

  it("says the register is locked (DEV-002)", async () => {
    const { heartbeat } = await enrolled(() => ({
      status: 403,
      body: { code: "DEV-002", title: "Device locked" },
    }));
    expect((await heartbeat.beat()).connection.state).toBe("DEVICE_LOCKED");
  });

  it("fails on an answer it can't read", async () => {
    const { heartbeat } = await enrolled(() => ({ status: 200, body: { serverTime: "noon" } }));
    expect((await heartbeat.beat()).connection.state).toBe("FAILED");
  });

  it("sends one at a time: a second ask waits for the first's answer", async () => {
    const { api, heartbeat } = await enrolled(() => answer(NOW.toISOString()));
    await Promise.all([heartbeat.beat(), heartbeat.beat()]);
    expect(api.calls.filter((c) => c.url.endsWith("/sync/v1/heartbeat"))).toHaveLength(1);
  });

  it("only notes that the register isn't set up yet, and calls nobody", async () => {
    const heartbeat = new Heartbeat({
      server: () => undefined,
      storage: () => Promise.resolve(DISK),
      appVersion: "1.6.0",
    });
    expect((await heartbeat.beat()).connection.state).toBe("NOT_ENROLLED");
  });

  it("is checking until the first answer", () => {
    const heartbeat = new Heartbeat({
      server: () => undefined,
      storage: () => Promise.resolve(DISK),
      appVersion: "1.6.0",
    });
    expect(heartbeat.status().connection).toEqual({
      state: "CHECKING",
      checkedAt: null,
      latencyMs: null,
      lastOnlineAt: null,
    });
  });

  it("beats at start and then every minute until stopped", async () => {
    vi.useFakeTimers();
    const beats = vi.fn(() => Promise.resolve(DISK));
    const heartbeat = new Heartbeat({ server: () => undefined, storage: beats, appVersion: "1" });
    heartbeat.start();
    expect(beats).toHaveBeenCalledTimes(1);
    await vi.advanceTimersByTimeAsync(60_000);
    expect(beats).toHaveBeenCalledTimes(2);
    heartbeat.stop();
    await vi.advanceTimersByTimeAsync(120_000);
    expect(beats).toHaveBeenCalledTimes(2);
  });
});

describe("storage", () => {
  it("reads the disk's free space and the database with its WAL", async () => {
    writeFileSync(join(dir, "register.db-wal"), Buffer.alloc(1024 * 1024));
    const storage = await storageOf(dir);
    expect(storage.freeMb).toBeGreaterThan(0);
    expect(storage.databaseMb).toBeGreaterThanOrEqual(1);
  });

  it("is unknown for a folder that isn't there", async () => {
    expect(await storageOf(join(dir, "gone"))).toEqual({ freeMb: null, databaseMb: null });
  });
});

describe("app versions, ordered as the server orders them (DEVC-05)", () => {
  it.each([
    ["1.6.0", "1.7.0-rc.1"],
    ["1.7.0-rc.1", "1.7.0-rc.2"],
    ["1.7.0-rc.2", "1.7.0"],
    ["1.7.0", "1.10.0"],
    ["1.7.0-rc.2", "1.7.0-rc.10"],
    ["1.7.0-1", "1.7.0-alpha"],
    ["1.7.0-rc", "1.7.0-rc.1"],
  ])("%s comes before %s", (older, newer) => {
    expect(compareVersions(older, newer)).toBe(-1);
    expect(compareVersions(newer, older)).toBe(1);
  });

  it("ignores the build part", () => {
    expect(compareVersions("1.7.0+b.7", "1.7.0")).toBe(0);
  });

  it("can't compare what isn't a version", () => {
    expect(compareVersions("1.7", "1.7.0")).toBeUndefined();
    expect(compareVersions("1.7.0", "latest")).toBeUndefined();
  });
});
