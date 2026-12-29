// The hardened register window (REGA-01), in the real Electron: what the page can and can't reach.
// ../Doc/security.html#register-security.
import { expect, test, type ElectronApplication, type Page } from "@playwright/test";
import { contentSecurityPolicy } from "../src/csp.js";
import { info, launch, newDataDir, removeDataDir } from "./launch.js";

let app: ElectronApplication;
let page: Page;
let dataDir: string;

test.beforeAll(async () => {
  // Made here, not at the top: Playwright loads this file in more than one process.
  dataDir = newDataDir();
  ({ app, page } = await launch(dataDir));
});

test.afterAll(async () => {
  await app.close();
  removeDataDir(dataDir);
});

test("opens the register UI from app://register", async () => {
  // A new register opens on device setup (R-01).
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Set up this register");
  expect(page.url()).toBe("app://register/index.html");
  await expect(page).toHaveTitle("RetailOS Register");
  // Its stylesheet came through the CSP too.
  expect(await page.evaluate(() => document.styleSheets.length)).toBeGreaterThan(0);
});

test("the page runs sandboxed, with no Node in it", async () => {
  const sandboxed = await app.evaluate(({ BrowserWindow, app: electronApp }) => {
    const [window] = BrowserWindow.getAllWindows();
    const pid = window?.webContents.getOSProcessId();
    return electronApp.getAppMetrics().find((metric) => metric.pid === pid)?.sandboxed;
  });
  expect(sandboxed).toBe(true);
  expect(
    await page.evaluate(() => [typeof require, typeof process, typeof module, typeof Buffer]),
  ).toEqual(["undefined", "undefined", "undefined", "undefined"]);
});

test("the page gets the bridge's functions and nothing else", async () => {
  const bridge = await page.evaluate(() => {
    const retailos = (window as unknown as { retailos: Record<string, unknown> }).retailos;
    return Object.entries(retailos).map(([name, value]) => `${name}:${typeof value}`);
  });
  expect(bridge).toEqual([
    "info:function",
    "device:function",
    "enroll:function",
    "staff:function",
    "signIn:function",
    "person:function",
    "signOut:function",
    "status:function",
    "testConnection:function",
    "settings:function",
    "saveSettings:function",
    "lock:function",
    "checkLock:function",
  ]);

  expect(await info(page)).toMatchObject({
    version: "0.0.0",
    platform: process.platform,
    packaged: false,
  });
});

// Playwright's evaluate goes through DevTools, which Chromium lets past the CSP's eval rule, so
// that rule is checked as the header the page is sent; an injected inline script shows it applies.
test("the CSP runs no inline script, and the page is sent it", async () => {
  const injected = await page.evaluate(() => {
    const script = document.createElement("script");
    script.textContent = "document.documentElement.dataset.injected = 'yes'";
    document.body.append(script);
    return document.documentElement.dataset["injected"] ?? "no";
  });
  expect(injected).toBe("no");

  const policy = await page.evaluate(() =>
    fetch("app://register/index.html").then((response) =>
      response.headers.get("content-security-policy"),
    ),
  );
  expect(policy).toBe(contentSecurityPolicy("http://localhost:8080"));
});

test("the page can't leave, open windows, or call other sites", async () => {
  await page.evaluate(() => {
    window.location.href = "https://example.com/";
  });
  await page.waitForTimeout(500);
  expect(page.url()).toBe("app://register/index.html");

  expect(await page.evaluate(() => window.open("https://example.com/") === null)).toBe(true);
  expect(app.windows()).toHaveLength(1);

  const fetched = await page.evaluate(() =>
    fetch("https://example.com/").then(
      () => "answered",
      () => "refused",
    ),
  );
  expect(fetched).toBe("refused");
});

test("the page gets no device permissions", async () => {
  const state = await page.evaluate(
    async () => (await navigator.permissions.query({ name: "geolocation" })).state,
  );
  expect(state).toBe("denied");
});

test("files outside the UI's build aren't served", async () => {
  const status = await page.evaluate(() =>
    fetch("app://register/..%2f..%2fpackage.json").then((response) => response.status),
  );
  expect(status).toBe(404);
});
