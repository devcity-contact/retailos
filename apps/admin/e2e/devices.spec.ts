// A-83 Devices in a real browser, on the production build (ADMA-08).
import { expect, test } from "@playwright/test";
import { fakeApi } from "./fakeApi";

test("an owner opens Devices from Branches and locks a lost one", async ({ page, isMobile }) => {
  await fakeApi(page);
  await page.goto("/");
  if (isMobile) await page.getByRole("button", { name: "Menu" }).click();
  await page.getByRole("link", { name: "Branches" }).last().click();
  await page.getByRole("link", { name: "Open Devices" }).click();

  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Devices");
  const details = page.getByRole("region", { name: "GAL01-R01" });
  await expect(details.getByText("Online").first()).toBeVisible();

  await details.getByRole("button", { name: "Lock device" }).click();
  const dialog = page.getByRole("dialog", { name: "Lock GAL01-R01?" });
  await dialog.getByLabel("Reason").fill("Tablet stolen");
  await dialog.getByRole("button", { name: "Lock device" }).click();

  await expect(page.getByText("GAL01-R01 locked", { exact: true })).toBeVisible();
  await expect(details.getByRole("button", { name: "Unlock" })).toBeVisible();
});

test("someone without device.manage is told the page isn't for them", async ({ page }) => {
  await fakeApi(page, { role: { name: "Accountant", permissions: ["report.view"] } });
  await page.goto("/settings/devices");

  await expect(page.getByRole("heading", { name: "This page isn't for you" })).toBeVisible();
});
