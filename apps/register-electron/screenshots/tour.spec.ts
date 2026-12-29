// The register's user stories, step by step, as pictures for the User guide (REGA-02 to REGA-07).
// Each test is one story; each shot() is one numbered step in ../Doc/user-guide.html.
import { expect, test, type Page } from "@playwright/test";
import { mkdirSync, writeFileSync } from "node:fs";
import { join, resolve } from "node:path";
import { CODE, MANAGER_PIN, PIN, fakeServer } from "../e2e/fakeServer.js";
import { launch, newDataDir, removeDataDir } from "../e2e/launch.js";

const DIR = resolve(
  process.env["SCREENSHOTS_DIR"] ??
    join(import.meta.dirname, "../../../../Doc/assets/screens/register"),
);
mkdirSync(DIR, { recursive: true });

async function shot(page: Page, name: string) {
  await page.mouse.move(0, 0);
  await page.screenshot({
    path: join(DIR, `${name}.jpg`),
    type: "jpeg",
    quality: 82,
    animations: "disabled",
    caret: "hide",
  });
}

const heading = (page: Page) => page.getByRole("heading", { level: 1 });

let api: Awaited<ReturnType<typeof fakeServer>>;
test.beforeAll(async () => {
  api = await fakeServer();
});
test.afterAll(async () => {
  await api.close();
});

async function typePin(page: Page, pin: string) {
  for (const digit of pin) await page.getByRole("button", { name: digit, exact: true }).click();
}

test("setting up a register, signing in, status and settings (R-01, R-02, R-19, R-20)", async () => {
  const dir = newDataDir();
  const { app, page } = await launch(dir, api.url);

  await expect(page.getByLabel("Enrollment code")).toBeVisible();
  await page.getByLabel("Enrollment code").fill("K7QM-3XZP-9WTB");
  await shot(page, "r01-1-setup-code");
  await page.getByLabel("Enrollment code").fill(CODE);
  await page.getByRole("button", { name: "Enroll this register" }).click();

  await expect(heading(page)).toHaveText("Who's working?");
  await expect(page.getByRole("status")).toContainText("is set up");
  await shot(page, "r02-1-whos-working");

  await page.getByRole("button", { name: /Sachini Kumari/ }).click();
  await typePin(page, "9999");
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page.getByRole("alert")).toContainText("Wrong PIN");
  await shot(page, "r02-2-wrong-pin");
  await typePin(page, PIN);
  await shot(page, "r02-3-pin-typed");
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(heading(page)).toHaveText("Hello, Sachini Kumari");
  await shot(page, "r02-4-signed-in");

  await page.getByRole("button", { name: "Register status" }).click();
  await page.getByRole("button", { name: "Test connection" }).click();
  await expect(page.getByRole("region", { name: "Connection" })).toContainText(/Online · \d+ ms/);
  await shot(page, "r19-1-status");
  await page.getByRole("button", { name: "Back" }).click();

  await page.getByRole("button", { name: "Sign out" }).click();
  await page.getByRole("button", { name: /Nimal Perera/ }).click();
  await typePin(page, MANAGER_PIN);
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(heading(page)).toHaveText("Hello, Nimal Perera");
  await shot(page, "r20-1-manager-signed-in");

  await page.getByRole("button", { name: "Device settings" }).click();
  await page
    .getByRole("group", { name: "Connection" })
    .getByRole("button", { name: "Network" })
    .click();
  await page.getByLabel("Printer address").fill("192.168.1.50");
  await shot(page, "r20-2-printer");
  await page.getByRole("button", { name: "Scanner" }).click();
  await page.getByLabel("Test the scanner").fill("4791111000011");
  await page.getByLabel("Test the scanner").press("Enter");
  await shot(page, "r20-3-scanner");
  await page.getByRole("button", { name: "Display & language" }).click();
  await shot(page, "r20-4-display");
  await page.getByRole("button", { name: "Save" }).click();
  await expect(page.getByText("Saved on this register.")).toBeVisible();
  await shot(page, "r20-5-saved");

  await app.close();
  removeDataDir(dir);
});

test("a locked register (REGA-07)", async () => {
  const dir = newDataDir();
  const { app, page } = await launch(dir, api.url);
  await page.getByLabel("Enrollment code").fill(CODE);
  await page.getByRole("button", { name: "Enroll this register" }).click();
  await expect(heading(page)).toHaveText("Who's working?");

  api.settings.locked = true;
  await page.getByRole("button", { name: "Register status" }).click();
  await page.getByRole("button", { name: "Test connection" }).click();
  await expect(heading(page)).toHaveText("This register is locked", { timeout: 10_000 });
  await page.getByRole("button", { name: "Check again" }).click();
  await expect(page.getByRole("alert")).toContainText("Still locked");
  await shot(page, "rlock-1-locked");
  api.settings.locked = false;

  await app.close();
  removeDataDir(dir);
});

test("data that can't be opened (REGA-02)", async () => {
  const dir = newDataDir();
  const first = await launch(dir, api.url);
  await first.app.close();
  writeFileSync(join(dir, "register.key"), "a key from another computer");

  const { app, page } = await launch(dir, api.url);
  await expect(page.getByRole("alert")).toContainText("Code for support: KEY_UNREADABLE");
  await shot(page, "rdata-1-cant-open");
  await app.close();
  removeDataDir(dir);
});
