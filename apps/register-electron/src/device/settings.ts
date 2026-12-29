// This register's device settings (REGA-06, R-20): its printer, scanner, theme and language, kept in
// the encrypted local database (device_setting, one JSON value per section). Anyone at the till may
// read them, since the language and theme apply before sign-in and they hold no secrets. Only
// someone signed in with device.manage at this branch may change them, checked here and not in the
// page, and each change is audited on the register (local_audit) for push sync to send on.
// ../Doc/user-guide.html#register-settings.
import type { Database } from "better-sqlite3-multiple-ciphers";
import { z } from "zod";
import { uuidv7 } from "./uuid.js";

/** The permission that changes a register's settings, as in the back office's Devices. */
export const DEVICE_MANAGE = "device.manage";

// A host name or an IPv4 address, as typed for a network printer.
const HOST =
  /^(?=.{1,253}$)[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?(?:\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)*$/;

const printer = z
  .object({
    connection: z.enum(["usb", "network"]),
    /** The printer's host name or IP address; for a network printer only. */
    address: z.string().regex(HOST).nullable(),
    port: z.number().int().min(1).max(65_535),
    paperWidth: z.union([z.literal(80), z.literal(58)]),
    /** Prints Sinhala and Tamil lines as an image, for printers without those fonts. */
    rasterScripts: z.boolean(),
    /** Opens the drawer, wired to the printer, on a cash sale. */
    drawerOnCash: z.boolean(),
    copies: z.union([z.literal(1), z.literal(2)]),
  })
  .strict()
  .refine((p) => p.connection !== "network" || p.address !== null, {
    message: "A network printer needs its address",
    path: ["address"],
  });

const scanner = z
  .object({
    suffix: z.enum(["enter", "tab", "none"]),
    /** Characters some scanners put before the code, to drop. */
    prefix: z.string().max(4),
    beep: z.boolean(),
  })
  .strict();

const display = z
  .object({
    /** light by default: shops are bright. system follows Windows. */
    theme: z.enum(["light", "dark", "system"]),
    language: z.enum(["en", "si", "ta"]),
  })
  .strict();

export const deviceSettings = z.object({ printer, scanner, display }).strict();

export type DeviceSettings = z.infer<typeof deviceSettings>;
type Section = keyof DeviceSettings;
const SECTIONS: Section[] = ["printer", "scanner", "display"];

export const DEFAULT_SETTINGS: DeviceSettings = {
  printer: {
    connection: "usb",
    address: null,
    port: 9100,
    paperWidth: 80,
    rasterScripts: true,
    drawerOnCash: true,
    copies: 1,
  },
  scanner: { suffix: "enter", prefix: "", beep: true },
  display: { theme: "light", language: "en" },
};

/** Why settings weren't saved; the screen says what to do for each. */
export type SettingsProblem =
  /** Nobody is signed in, or they don't hold device.manage at this branch. */
  | "NOT_ALLOWED"
  /** A value isn't one the register takes. */
  | "INVALID"
  /** The local database isn't open, or the register isn't enrolled. */
  | "DATABASE";

export type SaveSettingsResult =
  { ok: true; settings: DeviceSettings } | { ok: false; problem: SettingsProblem };

/** The saved settings, each section falling back to its defaults if none (or an unreadable one). */
export function readSettings(db: Database | undefined): DeviceSettings {
  const rows = (db?.prepare("select key, value from device_setting").all() ?? []) as {
    key: string;
    value: string;
  }[];
  const saved = new Map(rows.map((row) => [row.key, row.value]));
  const section = <S extends Section>(key: S): DeviceSettings[S] => {
    const value = saved.get(key);
    if (value === undefined) return DEFAULT_SETTINGS[key];
    try {
      const parsed = deviceSettings.shape[key].safeParse(JSON.parse(value));
      return parsed.success ? (parsed.data as DeviceSettings[S]) : DEFAULT_SETTINGS[key];
    } catch {
      return DEFAULT_SETTINGS[key];
    }
  };
  return { printer: section("printer"), scanner: section("scanner"), display: section("display") };
}

export interface SaveDeps {
  db: Database | undefined;
  /** The person signed in now, if they hold device.manage here. */
  manager: () => { userId: string } | undefined;
  /** This register's device id, which the audit entries are about. */
  deviceId: () => string | undefined;
  now?: () => Date;
}

/**
 * Saves the settings the page sent, if the person signed in may. Only changed sections are written,
 * with one audit entry (device.settings_changed) holding them before and after, in one transaction.
 */
export function saveSettings(sent: unknown, deps: SaveDeps): SaveSettingsResult {
  const person = deps.manager();
  if (!person) return { ok: false, problem: "NOT_ALLOWED" };
  const parsed = deviceSettings.safeParse(sent);
  if (!parsed.success) return { ok: false, problem: "INVALID" };
  const { db } = deps;
  const deviceId = deps.deviceId();
  if (!db || !deviceId) return { ok: false, problem: "DATABASE" };

  const now = (deps.now ?? (() => new Date()))();
  const before = readSettings(db);
  const after = parsed.data;
  const changed = SECTIONS.filter(
    (key) => JSON.stringify(before[key]) !== JSON.stringify(after[key]),
  );
  if (changed.length === 0) return { ok: true, settings: before };

  const pick = (settings: DeviceSettings) =>
    JSON.stringify(Object.fromEntries(changed.map((key) => [key, settings[key]])));
  const write = db.prepare(
    `insert into device_setting (key, value, updated_at, updated_by) values (?, ?, ?, ?)
     on conflict (key) do update set value = excluded.value, updated_at = excluded.updated_at,
       updated_by = excluded.updated_by`,
  );
  const audit = db.prepare(
    `insert into local_audit (id, occurred_at, actor_id, action, entity, entity_id, before, after)
     values (?, ?, ?, 'device.settings_changed', 'device', ?, ?, ?)`,
  );
  db.transaction(() => {
    for (const key of changed) {
      write.run(key, JSON.stringify(after[key]), now.toISOString(), person.userId);
    }
    audit.run(uuidv7(now), now.toISOString(), person.userId, deviceId, pick(before), pick(after));
  })();
  return { ok: true, settings: readSettings(db) };
}
