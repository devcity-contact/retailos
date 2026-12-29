// The Windows shell's main process (REGA-01): one hardened window around the register UI.
// ../Doc/security.html#register-security, ../Doc/architecture.html#register.
import { BrowserWindow, Menu, app, ipcMain, protocol, safeStorage, session } from "electron";
import { readFile } from "node:fs/promises";
import { join, resolve } from "node:path";
import type { DatabaseStatus } from "./bridge.js";
import { contentSecurityPolicy } from "./csp.js";
import { openRegisterDatabase, problemOf, type Database } from "./db/database.js";
import type { KeyProtector } from "./db/key.js";
import { deviceStatus, enroll, enrolledBranch, type EnrollResult } from "./device/enroll.js";
import { Heartbeat, storageOf } from "./device/heartbeat.js";
import { DeviceLock } from "./device/lock.js";
import { DeviceServer } from "./device/server.js";
import { DEVICE_MANAGE, readSettings, saveSettings } from "./device/settings.js";
import { PinSignIn } from "./device/signin.js";
import { appFile } from "./files.js";
import { answerBridge } from "./ipc.js";
import { APP_SCHEME, START_URL, apiOrigin, isAppUrl, mayRequest } from "./origin.js";
import { windowOptions } from "./window.js";

const packaged = app.isPackaged;
const api = apiOrigin(process.env["RETAILOS_API_URL"], packaged);
const csp = contentSecurityPolicy(api);
// The register UI's build: beside the app once installed, apps/register/dist in the repository.
const ui = packaged
  ? join(process.resourcesPath, "register")
  : resolve(import.meta.dirname, "../../register/dist");

// The local database's folder: the app's user data, or a test's own folder when started from the
// repository (e2e/).
const dataDir = (!packaged && process.env["RETAILOS_DATA_DIR"]) || app.getPath("userData");

// The database key, wrapped by Windows DPAPI for this user (REGA-02).
const dpapi: KeyProtector = {
  available: () => safeStorage.isEncryptionAvailable(),
  protect: (plain) => safeStorage.encryptString(plain.toString("base64")),
  unprotect: (wrapped) => Buffer.from(safeStorage.decryptString(wrapped), "base64"),
};
let database: Database | undefined;

// Every renderer in Chromium's sandbox, whatever a window asks for.
app.enableSandbox();

// One register app per computer: a second start brings the window forward.
if (!app.requestSingleInstanceLock()) {
  app.quit();
} else {
  protocol.registerSchemesAsPrivileged([
    {
      scheme: APP_SCHEME,
      privileges: { standard: true, secure: true, supportFetchAPI: true, codeCache: true },
    },
  ]);
  app.on("second-instance", () => {
    const [window] = BrowserWindow.getAllWindows();
    if (window?.isMinimized()) window.restore();
    window?.focus();
  });
  app.on("web-contents-created", (_, contents) => {
    // Never leave the register's page, open another window, or embed a webview.
    contents.on("will-frame-navigate", (event) => {
      if (!isAppUrl(event.url)) event.preventDefault();
    });
    contents.on("will-redirect", (event) => {
      if (!isAppUrl(event.url)) event.preventDefault();
    });
    contents.on("will-attach-webview", (event) => event.preventDefault());
    contents.setWindowOpenHandler(() => ({ action: "deny" }));
  });
  app.on("window-all-closed", () => app.quit());
  app.on("will-quit", () => database?.close());
  void app.whenReady().then(start);
}

async function start() {
  if (packaged) Menu.setApplicationMenu(null);
  const shell = session.defaultSession;
  // No camera, microphone, location, notifications, USB or serial for the page: devices are the
  // main process's job (DeviceBridge).
  shell.setPermissionRequestHandler((_, __, callback) => callback(false));
  shell.setPermissionCheckHandler(() => false);
  shell.setDevicePermissionHandler(() => false);
  // Nothing leaves the app but calls to the server.
  shell.webRequest.onBeforeRequest((details, callback) => {
    callback({ cancel: !mayRequest(details.url, api, packaged) });
  });

  protocol.handle(APP_SCHEME, async (request) => {
    const file = appFile(ui, request.url);
    if (!file) return new Response(null, { status: 404 });
    try {
      return new Response(await readFile(file.path), {
        headers: {
          "content-type": file.type,
          "content-security-policy": csp,
          "x-content-type-options": "nosniff",
        },
      });
    } catch {
      return new Response(null, { status: 404 });
    }
  });

  // The window opens either way: if the database can't be opened, the register UI says why.
  let status: DatabaseStatus;
  try {
    const opened = openRegisterDatabase(dataDir, dpapi);
    database = opened.db;
    status = { ready: true, schemaVersion: opened.schemaVersion };
  } catch (error) {
    status = { ready: false, problem: problemOf(error) };
  }

  // The register's calls as itself, once it is enrolled (REGA-04).
  // A locked register (REGA-07) is remembered, and signs out whoever is on it.
  const lock = new DeviceLock(() => database);
  let server: DeviceServer | undefined;
  const deviceServer = () => {
    if (!server && database && deviceStatus(database).enrolled) {
      server = new DeviceServer({
        db: database,
        api,
        appVersion: app.getVersion(),
        onRefused: () => {
          lock.refused();
          signIns.signOut();
        },
        onAdmitted: () => lock.admitted(),
      });
    }
    return server;
  };
  const signIns = new PinSignIn(
    deviceServer,
    () => enrolledBranch(database),
    () => lock.isLocked(),
  );
  // Every minute from start; before enrollment it only notes that (REGA-05).
  const heartbeat = new Heartbeat({
    server: deviceServer,
    storage: () => storageOf(dataDir),
    appVersion: app.getVersion(),
  });
  heartbeat.start();
  app.on("will-quit", () => heartbeat.stop());

  // One enrollment at a time: a second tap waits for the first's answer.
  let enrolling: Promise<EnrollResult> | undefined;
  answerBridge(ipcMain, {
    info: () => ({
      version: app.getVersion(),
      platform: process.platform,
      packaged,
      database: status,
    }),
    device: () => deviceStatus(database),
    enroll: (code) => {
      enrolling ??= enroll(code, { db: database, api, appVersion: app.getVersion() })
        .then((result) => {
          // Report at once, rather than at the next minute.
          if (result.ok) void heartbeat.beat();
          return result;
        })
        .finally(() => {
          enrolling = undefined;
        });
      return enrolling;
    },
    staff: () => signIns.staff(),
    signIn: (userId, pin) => signIns.signIn(userId, pin),
    person: () => signIns.person() ?? null,
    signOut: () => signIns.signOut(),
    status: () => heartbeat.status(),
    testConnection: () => heartbeat.beat(),
    settings: () => readSettings(database),
    saveSettings: (settings) =>
      saveSettings(settings, {
        db: database,
        manager: () => signIns.holds(DEVICE_MANAGE),
        deviceId: () => {
          const device = deviceStatus(database);
          return device.enrolled ? device.deviceId : undefined;
        },
      }),
    lock: () => lock.status(),
    checkLock: async () => {
      await heartbeat.beat();
      return lock.status();
    },
  });

  const window = new BrowserWindow(
    windowOptions(join(import.meta.dirname, "preload.cjs"), packaged),
  );
  window.once("ready-to-show", () => window.show());
  await window.loadURL(START_URL);
}
