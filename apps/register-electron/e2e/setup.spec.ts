// R-01 Device setup (REGA-03) in the real app: the code typed on screen, the key pair made in the
// main process, POST /api/v1/devices/enroll answered by a stand-in server, and the enrollment kept
// in the encrypted database across a restart.
import { expect, test } from "@playwright/test";
import { fakeServer } from "./fakeServer.js";
import { launch, newDataDir, removeDataDir } from "./launch.js";

let api: Awaited<ReturnType<typeof fakeServer>>;

test.beforeAll(async () => {
  api = await fakeServer();
});

test.afterAll(async () => {
  await api.close();
});

test("a new register enrolls with its code, and stays enrolled", async () => {
  const dir = newDataDir();
  const first = await launch(dir, api.url);
  const { page } = first;
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Set up this register");

  await page.getByLabel("Enrollment code").fill("k7qm-3xzp-9wbb");
  await page.getByRole("button", { name: "Enroll this register" }).click();
  await expect(page.getByRole("alert")).toContainText("That code doesn't work");

  await page.getByLabel("Enrollment code").fill("K7QM-3XZP-9WTB");
  await page.getByRole("button", { name: "Enroll this register" }).click();
  await expect(page.getByRole("status")).toContainText("GAL01-R01 is set up");
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Who's working?");

  const last = api.seen.enrolled.at(-1);
  expect(last).toMatchObject({ code: "K7QM3XZP9WTB", platform: "WINDOWS" });
  // A P-256 SubjectPublicKeyInfo is 91 bytes.
  expect(Buffer.from(last?.publicKey ?? "", "base64")).toHaveLength(91);
  await first.app.close();

  const again = await launch(dir, api.url);
  await expect(again.page.getByRole("heading", { level: 1 })).toHaveText("Who's working?");
  await again.app.close();
  removeDataDir(dir);
});
