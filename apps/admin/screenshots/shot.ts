// Saves one step's picture for the User guide: a JPEG of the window, with animations and the caret
// off so each run gives the same picture.
import type { Locator, Page } from "@playwright/test";
import { mkdirSync } from "node:fs";
import { join, resolve } from "node:path";

const DIR = resolve(
  process.env["SCREENSHOTS_DIR"] ??
    join(import.meta.dirname, "../../../../Doc/assets/screens/admin"),
);
mkdirSync(DIR, { recursive: true });

/** The whole page as it is now, as <name>.jpg; `of` limits it to one part, such as a dialog. */
export async function shot(page: Page, name: string, of?: Locator): Promise<void> {
  await page.mouse.move(0, 0);
  const options = {
    path: join(DIR, `${name}.jpg`),
    type: "jpeg" as const,
    quality: 82,
    animations: "disabled" as const,
    caret: "hide" as const,
  };
  await (of ? of.screenshot(options) : page.screenshot({ ...options, fullPage: true }));
}
