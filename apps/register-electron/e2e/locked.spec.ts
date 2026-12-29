// A locked register (REGA-07), in the real app: locked in the back office, it signs the person out
// and shows the lock screen at its next contact, stays locked after a restart, and opens again once
// the server lets it in.
import { expect, test } from "@playwright/test";
import { CODE, PIN, fakeServer } from "./fakeServer.js";
import { launch, newDataDir, removeDataDir } from "./launch.js";

let api: Awaited<ReturnType<typeof fakeServer>>;

test.beforeAll(async () => {
  api = await fakeServer();
});

test.afterAll(async () => {
  await api.close();
});

test("a locked register stops, stays stopped after a restart, and opens when unlocked", async () => {
  const dir = newDataDir();
  let { app, page } = await launch(dir, api.url);
  await page.getByLabel("Enrollment code").fill(CODE);
  await page.getByRole("button", { name: "Enroll this register" }).click();
  await page.getByRole("button", { name: /Sachini Kumari/ }).click();
  for (const digit of PIN) await page.getByRole("button", { name: digit, exact: true }).click();
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Hello, Sachini Kumari");

  // The owner locks it; its next contact (here a connection test) hears DEV-002.
  api.settings.locked = true;
  await page.getByRole("button", { name: "Register status" }).click();
  await page.getByRole("button", { name: "Test connection" }).click();
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("This register is locked", {
    timeout: 10_000,
  });
  // Sachini was signed out.
  expect(
    await page.evaluate(() =>
      (window as unknown as { retailos: { person(): Promise<unknown> } }).retailos.person(),
    ),
  ).toBeNull();

  // A restart doesn't open it, even with the server away.
  await app.close();
  api.settings.down = true;
  ({ app, page } = await launch(dir, api.url));
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("This register is locked");
  await page.getByRole("button", { name: "Check again" }).click();
  await expect(page.getByRole("alert")).toContainText("Still locked.");

  // The server is back, and the owner unlocks it.
  api.settings.down = false;
  api.settings.locked = false;
  await page.getByRole("button", { name: "Check again" }).click();
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Who's working?");
  await app.close();
  removeDataDir(dir);
});
