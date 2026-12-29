// R-02 PIN sign-in, online (REGA-04), in the real app: the register signs for its own token with
// the key kept at enrollment, lists its branch's staff, and checks a PIN with the server. The
// person's token stays in the main process.
import { expect, test, type Page } from "@playwright/test";
import { CODE, IDS, PIN, fakeServer } from "./fakeServer.js";
import { launch, newDataDir, removeDataDir } from "./launch.js";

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

test("a cashier picks their name, types their PIN and is signed in", async () => {
  const dir = newDataDir();
  const { app, page } = await launch(dir, api.url);
  await page.getByLabel("Enrollment code").fill(CODE);
  await page.getByRole("button", { name: "Enroll this register" }).click();

  const staff = page.getByRole("list", { name: "Staff at this branch" });
  await expect(staff.getByRole("button")).toHaveText([/Nimal Perera/, /Sachini Kumari/]);
  // The register signed for its token with the key it made at enrollment.
  expect(api.seen.assertions.at(-1)).toMatchObject({
    valid: true,
    claims: { iss: IDS.device, tid: IDS.tenant, aud: "retailos" },
  });

  await staff.getByRole("button", { name: /Sachini Kumari/ }).click();
  await typePin(page, "9999");
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page.getByRole("alert")).toContainText("Wrong PIN.");

  await typePin(page, PIN);
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Hello, Sachini Kumari");
  expect(api.seen.pins.at(-1)).toEqual({
    userId: IDS.sachini,
    pin: PIN,
    deviceToken: "Bearer device-token",
  });

  // The person's token never reaches the page.
  const html = await page.content();
  expect(html).not.toContain("sachini-token");
  expect(
    await page.evaluate(() => JSON.stringify(localStorage) + JSON.stringify(sessionStorage)),
  ).not.toContain("token");

  await page.getByRole("button", { name: "Sign out" }).click();
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Who's working?");
  await app.close();
  removeDataDir(dir);
});
