// Device settings (REGA-06, R-20) in the real encrypted database: defaults, who may save them, the
// values' checks, and the audit entry each change leaves. e2e/settings.spec.ts does it on screen.
import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { openRegisterDatabase, type Database } from "../db/database.js";
import type { KeyProtector } from "../db/key.js";
import {
  DEFAULT_SETTINGS,
  readSettings,
  saveSettings,
  type DeviceSettings,
  type SaveDeps,
} from "./settings.js";
import { uuidv7 } from "./uuid.js";

const protector: KeyProtector = {
  available: () => true,
  protect: (plain) => Buffer.from(plain),
  unprotect: (wrapped) => Buffer.from(wrapped),
};

const DEVICE = "0193f6c2-0000-7000-8000-0000000000d1";
const NIMAL = "0193f6c2-0000-7000-8000-000000000002";
const NOW = new Date("2026-12-29T09:00:00Z");

let dir: string;
let db: Database;
let deps: SaveDeps;
beforeEach(() => {
  dir = mkdtempSync(join(tmpdir(), "retailos-settings-"));
  db = openRegisterDatabase(dir, protector).db;
  deps = { db, manager: () => ({ userId: NIMAL }), deviceId: () => DEVICE, now: () => NOW };
});
afterEach(() => {
  db.close();
  rmSync(dir, { recursive: true, force: true });
});

const networkPrinter: DeviceSettings = {
  ...DEFAULT_SETTINGS,
  printer: { ...DEFAULT_SETTINGS.printer, connection: "network", address: "192.168.1.50" },
};

interface AuditRow {
  id: string;
  occurred_at: string;
  actor_id: string;
  action: string;
  entity: string;
  entity_id: string;
  before: string;
  after: string;
}
const audit = () => db.prepare("select * from local_audit order by id").all() as AuditRow[];

describe("device settings", () => {
  it("are the defaults until saved: USB, 80 mm, Enter after a scan, light, English", () => {
    expect(readSettings(db)).toEqual(DEFAULT_SETTINGS);
    expect(readSettings(undefined)).toEqual(DEFAULT_SETTINGS);
  });

  it("are saved by a manager here, and kept", () => {
    expect(saveSettings(networkPrinter, deps)).toEqual({ ok: true, settings: networkPrinter });
    expect(readSettings(db)).toEqual(networkPrinter);
    const row = db.prepare("select * from device_setting where key = 'printer'").get();
    expect(row).toMatchObject({ updated_at: NOW.toISOString(), updated_by: NIMAL });
  });

  it("leave an audit entry with the changed sections before and after", () => {
    saveSettings(networkPrinter, deps);
    const [entry, ...more] = audit();
    expect(more).toHaveLength(0);
    expect(entry).toMatchObject({
      occurred_at: NOW.toISOString(),
      actor_id: NIMAL,
      action: "device.settings_changed",
      entity: "device",
      entity_id: DEVICE,
    });
    expect(JSON.parse(entry?.before ?? "")).toEqual({ printer: DEFAULT_SETTINGS.printer });
    expect(JSON.parse(entry?.after ?? "")).toEqual({ printer: networkPrinter.printer });
    expect(entry?.id).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-/);
  });

  it("change nothing, and audit nothing, when nothing changed", () => {
    expect(saveSettings(DEFAULT_SETTINGS, deps)).toEqual({ ok: true, settings: DEFAULT_SETTINGS });
    expect(audit()).toHaveLength(0);
    expect(db.prepare("select count(*) as n from device_setting").get()).toEqual({ n: 0 });
  });

  it("are refused to anyone without device.manage here, and stay as they were", () => {
    const result = saveSettings(networkPrinter, { ...deps, manager: () => undefined });
    expect(result).toEqual({ ok: false, problem: "NOT_ALLOWED" });
    expect(readSettings(db)).toEqual(DEFAULT_SETTINGS);
    expect(audit()).toHaveLength(0);
  });

  it.each([
    [
      "a network printer without an address",
      { printer: { ...networkPrinter.printer, address: null } },
    ],
    ["an address that isn't a host", { printer: { ...networkPrinter.printer, address: "a b;c" } }],
    ["a port out of range", { printer: { ...DEFAULT_SETTINGS.printer, port: 70_000 } }],
    ["another paper width", { printer: { ...DEFAULT_SETTINGS.printer, paperWidth: 72 } }],
    ["three copies", { printer: { ...DEFAULT_SETTINGS.printer, copies: 3 } }],
    ["a long prefix", { scanner: { ...DEFAULT_SETTINGS.scanner, prefix: "ABCDE" } }],
    ["another language", { display: { ...DEFAULT_SETTINGS.display, language: "fr" } }],
    ["a field it doesn't know", { display: { ...DEFAULT_SETTINGS.display, font: "big" } }],
  ])("refuse %s", (_, change) => {
    const result = saveSettings({ ...DEFAULT_SETTINGS, ...change }, deps);
    expect(result).toEqual({ ok: false, problem: "INVALID" });
    expect(audit()).toHaveLength(0);
  });

  it("refuse what isn't settings at all", () => {
    expect(saveSettings("printer", deps)).toEqual({ ok: false, problem: "INVALID" });
    expect(saveSettings(null, deps)).toEqual({ ok: false, problem: "INVALID" });
  });

  it("fall back to the defaults for a section that can't be read", () => {
    db.prepare(
      "insert into device_setting (key, value, updated_at, updated_by) values ('scanner', '{', ?, ?)",
    ).run(NOW.toISOString(), NIMAL);
    expect(readSettings(db).scanner).toEqual(DEFAULT_SETTINGS.scanner);
  });

  it("keep their audit entries unchanged", () => {
    saveSettings(networkPrinter, deps);
    expect(() => db.prepare("update local_audit set actor_id = 'someone'").run()).toThrow(
      /append-only/,
    );
  });
});

describe("UUIDv7", () => {
  it("is version 7 with the RFC variant, and starts with the time", () => {
    const id = uuidv7(NOW);
    expect(id).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/);
    expect(Number.parseInt(id.replace(/-/g, "").slice(0, 12), 16)).toBe(NOW.getTime());
  });

  it("sorts by time, and differs each time", () => {
    const earlier = uuidv7(new Date(NOW.getTime() - 1));
    const later = uuidv7(NOW);
    expect(earlier < later).toBe(true);
    expect(uuidv7(NOW)).not.toBe(uuidv7(NOW));
  });
});
