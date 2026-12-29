// R-20 device settings (REGA-06), in the real app: a manager changes the printer and the language,
// they are kept in the encrypted database across a restart, and a cashier isn't offered them.
import { expect, test, type Page } from "@playwright/test";
import { CODE, MANAGER_PIN, PIN, fakeServer } from "./fakeServer.js";
import { launch, newDataDir, removeDataDir } from "./launch.js";

let api: Awaited<ReturnType<typeof fakeServer>>;

test.beforeAll(async () => {
  api = await fakeServer();
});

test.afterAll(async () => {
  await api.close();
});

async function signIn(page: Page, name: string, pin: string) {
  await page.getByRole("button", { name: new RegExp(name) }).click();
  for (const digit of pin) await page.getByRole("button", { name: digit, exact: true }).click();
  await page.getByRole("button", { name: "Sign in" }).click();
}

test("a manager sets up the printer and language, and they stay after a restart", async () => {
  const dir = newDataDir();
  let { app, page } = await launch(dir, api.url);
  await page.getByLabel("Enrollment code").fill(CODE);
  await page.getByRole("button", { name: "Enroll this register" }).click();

  // A cashier isn't offered the settings.
  await signIn(page, "Sachini Kumari", PIN);
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Hello, Sachini Kumari");
  await expect(page.getByRole("button", { name: "Device settings" })).toHaveCount(0);
  await page.getByRole("button", { name: "Sign out" }).click();

  await signIn(page, "Nimal Perera", MANAGER_PIN);
  await page.getByRole("button", { name: "Device settings" }).click();
  await page
    .getByRole("group", { name: "Connection" })
    .getByRole("button", { name: "Network" })
    .click();
  await page.getByLabel("Printer address").fill("192.168.1.50");
  await page
    .getByRole("group", { name: "Paper width" })
    .getByRole("button", { name: "58 mm" })
    .click();
  await page.getByRole("button", { name: "Display & language" }).click();
  await page.getByRole("button", { name: "සිංහල" }).click();
  await page.getByRole("button", { name: "Save" }).click();
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("උපාංග සැකසුම්");

  // The settings were checked and kept by the main process, not the page.
  const kept = await page.evaluate(() =>
    (window as unknown as { retailos: { settings(): Promise<unknown> } }).retailos.settings(),
  );
  expect(kept).toMatchObject({
    printer: { connection: "network", address: "192.168.1.50", paperWidth: 58 },
    display: { language: "si" },
  });
  // The page can't save anything the shell doesn't take.
  const odd = await page.evaluate(() =>
    (
      window as unknown as { retailos: { saveSettings(s: unknown): Promise<unknown> } }
    ).retailos.saveSettings({ printer: { copies: 9 } }),
  );
  expect(odd).toEqual({ ok: false, problem: "INVALID" });

  await app.close();
  ({ app, page } = await launch(dir, api.url));
  // After a restart nobody is signed in, and the register starts in Sinhala.
  await expect(page.locator("html")).toHaveAttribute("lang", "si");
  await expect(page.getByRole("heading", { level: 1 })).not.toHaveText("Who's working?");
  const after = await page.evaluate(
    (settings) =>
      (
        window as unknown as { retailos: { saveSettings(s: unknown): Promise<unknown> } }
      ).retailos.saveSettings(settings),
    kept,
  );
  // ...and nobody signed in may save.
  expect(after).toEqual({ ok: false, problem: "NOT_ALLOWED" });
  await app.close();
  removeDataDir(dir);
});
