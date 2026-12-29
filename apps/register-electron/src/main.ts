// The Windows shell's main process (REGA-01): one hardened window around the register UI.
// ../Doc/security.html#register-security, ../Doc/architecture.html#register.
import { BrowserWindow, Menu, app, ipcMain, protocol, session } from "electron";
import { readFile } from "node:fs/promises";
import { join, resolve } from "node:path";
import { contentSecurityPolicy } from "./csp.js";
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

  answerBridge(ipcMain, {
    info: () => ({ version: app.getVersion(), platform: process.platform, packaged }),
  });

  const window = new BrowserWindow(
    windowOptions(join(import.meta.dirname, "preload.cjs"), packaged),
  );
  window.once("ready-to-show", () => window.show());
  await window.loadURL(START_URL);
}
