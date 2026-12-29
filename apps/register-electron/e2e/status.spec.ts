// R-19 status (REGA-05), in the real app: the register sends its heartbeat as itself once enrolled,
// and the status screen shows what it learned, without anyone signing in.
import { expect, test } from "@playwright/test";
import { CODE, IDS, fakeServer } from "./fakeServer.js";
import { launch, newDataDir, removeDataDir } from "./launch.js";

let api: Awaited<ReturnType<typeof fakeServer>>;

test.beforeAll(async () => {
  api = await fakeServer();
});

test.afterAll(async () => {
  await api.close();
});

test("the register reports itself, and its status screen says how it is", async () => {
  const dir = newDataDir();
  const { app, page } = await launch(dir, api.url);
  await page.getByLabel("Enrollment code").fill(CODE);
  await page.getByRole("button", { name: "Enroll this register" }).click();
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Who's working?");

  // Enrolling sends the first heartbeat at once, as the register.
  await expect.poll(() => api.seen.heartbeats.length).toBeGreaterThan(0);
  const beat = api.seen.heartbeats[0];
  expect(beat?.appVersion).toBe("0.0.0");
  expect(beat?.body).toMatchObject({ queueDepth: 0, blockedItems: 0 });
  expect(beat?.body["freeDiskMb"]).toBeGreaterThan(0);
  expect(Date.parse(String(beat?.body["sentAt"]))).not.toBeNaN();

  await page.getByRole("button", { name: "Register status" }).click();
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Register status");
  const connection = page.getByRole("region", { name: "Connection" });
  await expect(connection).toContainText(/Online · \d+ ms/);
  await expect(page.getByRole("region", { name: "Clock" })).toContainText("In sync");
  await expect(page.getByRole("region", { name: "Storage" })).toContainText("GB free");
  const about = page.getByRole("region", { name: "App" });
  await expect(about).toContainText("Version 0.0.0");
  await expect(about).toContainText("Up to date");
  await expect(about).toContainText("GAL01 · Register R01");
  await expect(about).toContainText(`Device ${IDS.device}`);

  // The server goes away: Test connection says so.
  api.settings.down = true;
  await page.getByRole("button", { name: "Test connection" }).click();
  await expect(connection).toContainText("Offline");
  await expect(connection).toContainText("Needs attention");

  // It comes back, and wants a newer app.
  api.settings.down = false;
  api.settings.minimumAppVersion = "1.0.0";
  await page.getByRole("button", { name: "Test connection" }).click();
  await expect(connection).toContainText(/Online · \d+ ms/);
  await expect(about).toContainText("Update needed: RetailOS works with 1.0.0 or newer.");

  await page.getByRole("button", { name: "Back" }).click();
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Who's working?");
  api.settings.minimumAppVersion = null;
  await app.close();
  removeDataDir(dir);
});
