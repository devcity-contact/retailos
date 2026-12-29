// Starts the built shell for a test (REGA-01), with its own data folder so the local database
// (REGA-02) is a fresh one in a temporary folder, never the developer's own.
import { _electron as electron, type Page } from "@playwright/test";
import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join, resolve } from "node:path";
import type { AppInfo } from "../src/bridge.js";

export const newDataDir = () => mkdtempSync(join(tmpdir(), "retailos-register-"));

/** Deletes a test's data folder, once its app is closed. */
export const removeDataDir = (dir: string) => rmSync(dir, { recursive: true, force: true });

export async function launch(dataDir: string, api = "http://localhost:8080") {
  const app = await electron.launch({
    // No trailing separator: on Windows a final "\" would escape the closing quote of the argument.
    args: [resolve(import.meta.dirname, "..")],
    env: { ...process.env, RETAILOS_API_URL: api, RETAILOS_DATA_DIR: dataDir },
  });
  const page = await app.firstWindow();
  await page.waitForLoadState("domcontentloaded");
  return { app, page };
}

/** What `window.retailos.info()` answers in the page. */
export const info = (page: Page) =>
  page.evaluate(() =>
    (window as unknown as { retailos: { info(): Promise<AppInfo> } }).retailos.info(),
  );
