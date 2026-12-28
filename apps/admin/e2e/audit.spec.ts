// A-87 Audit log in a real browser, on the production build (ADMA-10).
import { expect, test } from "@playwright/test";
import { fakeApi } from "./fakeApi";

test("an owner opens the audit log and sees a change before and after", async ({
  page,
  isMobile,
}) => {
  await fakeApi(page);
  await page.goto("/");
  if (isMobile) await page.getByRole("button", { name: "Menu" }).click();
  await page.getByRole("link", { name: "Audit log" }).last().click();

  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Audit log");
  const entry = page.getByRole("button", { name: /You.*Branch changed/ });
  await entry.click();
  await expect(entry).toHaveAttribute("aria-expanded", "true");
  await expect(page.getByRole("row", { name: /name/ })).toContainText("Galle Fort");
});

test("someone without audit.view is told the page isn't for them", async ({ page }) => {
  await fakeApi(page, { role: { name: "Manager", permissions: ["device.manage"] } });
  await page.goto("/settings/audit");

  await expect(page.getByRole("heading", { name: "This page isn't for you" })).toBeVisible();
});
