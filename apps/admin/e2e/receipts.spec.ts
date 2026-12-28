// A-84 Receipts & templates in a real browser, on the production build (ADMA-09).
import { expect, test } from "@playwright/test";
import { fakeApi } from "./fakeApi";

test("an owner changes the receipt header, sees it in the preview, and saves", async ({
  page,
  isMobile,
}) => {
  await fakeApi(page);
  await page.goto("/");
  if (isMobile) await page.getByRole("button", { name: "Menu" }).click();
  await page.getByRole("link", { name: "Receipts" }).last().click();

  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Receipts");
  const receipt = page.getByLabel("Sample receipt");
  await expect(receipt).toContainText("Galle Fort Books");

  await page.getByLabel("Line 1 (business name)").fill("GALLE FORT BOOKS & MORE");
  await page.getByLabel("QR code for an e-receipt").check();
  await expect(receipt).toContainText("GALLE FORT BOOKS & MORE");
  await expect(receipt).toContainText("Scan for e-receipt");

  await page.getByRole("button", { name: "Save template" }).click();
  await expect(page.getByText("Receipt template saved", { exact: true })).toBeVisible();
});

test("someone without tenant.settings is told the page isn't for them", async ({ page }) => {
  await fakeApi(page, { role: { name: "Manager", permissions: ["device.manage"] } });
  await page.goto("/settings/receipts");

  await expect(page.getByRole("heading", { name: "This page isn't for you" })).toBeVisible();
});
