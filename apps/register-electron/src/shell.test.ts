// The shell's rules (REGA-01), without starting Electron. e2e/shell.spec.ts checks them in the app.
import { readFileSync } from "node:fs";
import { join, resolve } from "node:path";
import { describe, expect, it } from "vitest";
import { CHANNELS } from "./bridge.js";
import { contentSecurityPolicy } from "./csp.js";
import { Heartbeat } from "./device/heartbeat.js";
import { DEFAULT_SETTINGS } from "./device/settings.js";
import { appFile } from "./files.js";
import { answerBridge, fromApp } from "./ipc.js";
import { apiOrigin, isAppUrl, mayRequest } from "./origin.js";
import { windowOptions } from "./window.js";

describe("the window", () => {
  it("gives the page no Node, isolates the preload and sandboxes the renderer", () => {
    const prefs = windowOptions("preload.cjs", true).webPreferences;
    expect(prefs).toMatchObject({
      contextIsolation: true,
      sandbox: true,
      nodeIntegration: false,
      nodeIntegrationInWorker: false,
      nodeIntegrationInSubFrames: false,
      webSecurity: true,
      allowRunningInsecureContent: false,
      webviewTag: false,
      devTools: false,
    });
  });

  it("has DevTools only when started from the repository", () => {
    expect(windowOptions("preload.cjs", false).webPreferences?.devTools).toBe(true);
  });
});

describe("the CSP", () => {
  const csp = contentSecurityPolicy("https://api.example.lk");

  it("runs only the app's own scripts: no inline script, no eval", () => {
    expect(csp).toContain("default-src 'none'");
    expect(csp).toContain("script-src 'self';");
    expect(csp).not.toContain("unsafe-inline");
    expect(csp).not.toContain("unsafe-eval");
  });

  it("calls only the app and its server", () => {
    expect(csp).toContain("connect-src 'self' https://api.example.lk");
    expect(csp).toContain("object-src 'none'");
    expect(csp).toContain("frame-ancestors 'none'");
  });
});

describe("the server", () => {
  it("is HTTPS once installed", () => {
    expect(apiOrigin("https://api.example.lk/api/v1", true)).toBe("https://api.example.lk");
    expect(() => apiOrigin("http://api.example.lk", true)).toThrow(/HTTPS only/);
    expect(() => apiOrigin("http://localhost:8080", true)).toThrow(/HTTPS only/);
  });

  it("may be the local backend while developing", () => {
    expect(apiOrigin(undefined, false)).toBe("http://localhost:8080");
    expect(() => apiOrigin("http://192.168.1.20:8080", false)).toThrow(/HTTPS only/);
  });
});

describe("requests", () => {
  const api = "https://api.example.lk";

  it("go to the app's page and the server only", () => {
    expect(mayRequest("app://register/assets/index.js", api, true)).toBe(true);
    expect(mayRequest("https://api.example.lk/api/v1/me", api, true)).toBe(true);
    expect(mayRequest("https://example.com/", api, true)).toBe(false);
    expect(mayRequest("http://api.example.lk/api/v1/me", api, true)).toBe(false);
    expect(mayRequest("file:///C:/Windows/win.ini", api, true)).toBe(false);
    expect(mayRequest("not a url", api, true)).toBe(false);
  });

  it("include DevTools only while developing", () => {
    expect(mayRequest("devtools://devtools/bundled/x.html", api, false)).toBe(true);
    expect(mayRequest("devtools://devtools/bundled/x.html", api, true)).toBe(false);
  });

  it("navigate only within the app", () => {
    expect(isAppUrl("app://register/index.html")).toBe(true);
    expect(isAppUrl("app://other/index.html")).toBe(false);
    expect(isAppUrl("https://register/")).toBe(false);
  });
});

describe("app:// files", () => {
  const root = resolve("ui-dist");

  it("come from the UI's build folder", () => {
    expect(appFile(root, "app://register/")).toEqual({
      path: join(root, "index.html"),
      type: "text/html; charset=utf-8",
    });
    expect(appFile(root, "app://register/assets/index-a1b2.js")?.path).toBe(
      join(root, "assets", "index-a1b2.js"),
    );
  });

  it("never from outside it", () => {
    // The URL parser folds a plain ../ back to the root; an encoded one is caught here.
    expect(appFile(root, "app://register/../secret.html")?.path).toBe(join(root, "secret.html"));
    expect(appFile(root, "app://register/%2e%2e/secret.html")?.path).toBe(
      join(root, "secret.html"),
    );
    expect(appFile(root, "app://register/..%2f..%2fsecret.html")).toBeNull();
    expect(appFile(root, "app://register/..%5c..%5csecret.html")).toBeNull();
    expect(appFile(root, "app://register/assets%5cindex.js")).toBeNull();
    expect(appFile(root, "app://register/a%00.html")).toBeNull();
    expect(appFile(root, "app://other/index.html")).toBeNull();
  });

  it("only of the kinds a web build has", () => {
    expect(appFile(root, "app://register/run.exe")).toBeNull();
    expect(appFile(root, "app://register/notes")).toBeNull();
  });
});

describe("the bridge", () => {
  const frame = (url: string, parent: object | null = null) =>
    ({ senderFrame: { url, parent } }) as unknown as Parameters<typeof fromApp>[0];

  it("answers the register's own page only", () => {
    expect(fromApp(frame("app://register/index.html"))).toBe(true);
    expect(fromApp(frame("https://example.com/"))).toBe(false);
    expect(fromApp(frame("app://register/index.html", {}))).toBe(false);
    expect(fromApp({ senderFrame: null } as unknown as Parameters<typeof fromApp>[0])).toBe(false);
  });

  it("handles exactly the allowlisted channels, and refuses another page", async () => {
    const STATUS = new Heartbeat({
      server: () => undefined,
      storage: () => Promise.resolve({ freeMb: null, databaseMb: null }),
      appVersion: "1.0.0",
    }).status();
    const handled = new Map<string, (event: unknown, ...args: unknown[]) => unknown>();
    const info = { version: "1.0.0", platform: "win32", packaged: true };
    const ipc = {
      handle: (channel: string, listener: (event: unknown, ...args: unknown[]) => unknown) =>
        void handled.set(channel, listener),
    };
    answerBridge(ipc as never, {
      info: () => ({ ...info, database: { ready: true, schemaVersion: 1 } }),
      device: () => ({ enrolled: false }),
      enroll: () => ({ ok: false, problem: "CODE_FORMAT" }),
      staff: () => ({ ok: true, people: [] }),
      signIn: () => ({ ok: false, problem: "WRONG_PIN" }),
      person: () => null,
      signOut: () => undefined,
      status: () => STATUS,
      testConnection: () => STATUS,
      settings: () => DEFAULT_SETTINGS,
      saveSettings: () => ({ ok: false, problem: "NOT_ALLOWED" }),
      lock: () => ({ locked: false }),
      checkLock: () => ({ locked: false }),
    });

    expect([...handled.keys()]).toEqual(Object.values(CHANNELS));
    const answer = handled.get("app:info");
    expect(answer?.(frame("app://register/index.html"))).toMatchObject(info);
    expect(() => answer?.(frame("https://example.com/"))).toThrow(/Refused app:info/);
  });

  it("is what the preload exposes, channel for channel", () => {
    const preload = readFileSync(new URL("./preload.cts", import.meta.url), "utf8");
    const used = [...preload.matchAll(/invoke\("([^"]+)"/g)].map((match) => match[1]);
    expect(used.sort()).toEqual(Object.values(CHANNELS).sort());
    expect(preload).not.toMatch(/exposeInMainWorld\([^)]*ipcRenderer/);
  });
});
