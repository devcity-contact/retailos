// A-81 Branches & registers in a real browser, on the production build (ADMA-06).
import { expect, test } from "@playwright/test";
import { fakeApi } from "./fakeApi";

test("an owner adds a register, gets its enrollment code, and turns it off", async ({
  page,
  isMobile,
}) => {
  await fakeApi(page);
  await page.goto("/");
  if (isMobile) await page.getByRole("button", { name: "Menu" }).click();
  await page.getByRole("link", { name: "Branches" }).last().click();

  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Branches");
  await expect(page.getByRole("button", { name: /GAL01 · Galle Fort/ })).toHaveAttribute(
    "aria-pressed",
    "true",
  );
  await expect(page.getByText("No registers yet", { exact: false })).toBeVisible();

  await page.getByRole("button", { name: "Add a register" }).click();
  const add = page.getByRole("dialog", { name: "Add a register" });
  await expect(add.getByLabel("Register code")).toHaveValue("R01");
  await add.getByRole("button", { name: "Add a register" }).click();

  const enroll = page.getByRole("dialog", { name: "Enroll a device" });
  await expect(enroll.getByText("K7QM-3XZP-9WTB")).toBeVisible();
  await expect(enroll.getByRole("img", { name: "QR code of the enrollment code" })).toBeVisible();
  await enroll.getByRole("button", { name: "Done" }).click();

  await page.getByRole("button", { name: "Turn off GAL01-R01" }).click();
  await page
    .getByRole("dialog", { name: "Turn off GAL01-R01?" })
    .getByRole("button", { name: "Turn off" })
    .click();
  await expect(page.getByText("Off", { exact: true })).toBeVisible();
  await expect(page.getByRole("button", { name: "Turn on" })).toBeVisible();
});

test("someone without the permissions is told the page isn't for them", async ({ page }) => {
  await fakeApi(page, { role: { name: "Cashier", permissions: ["sale.create"] } });
  await page.goto("/settings/branches");

  await expect(page.getByRole("heading", { name: "This page isn't for you" })).toBeVisible();
});

test("a dialog closes with Escape and gives the focus back to its button", async ({ page }) => {
  await fakeApi(page);
  await page.goto("/settings/branches");

  const open = page.getByRole("button", { name: "Add a register" });
  await open.click();
  const add = page.getByRole("dialog", { name: "Add a register" });
  await expect(add.getByLabel("Register code")).toBeFocused();

  await page.keyboard.press("Escape");
  await expect(add).toBeHidden();
  await expect(open).toBeFocused();
});
