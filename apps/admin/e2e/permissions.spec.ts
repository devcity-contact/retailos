// The menus and pages follow the person's role, in a real browser on the production build (ADMA-04).
import { expect, test } from "@playwright/test";
import { fakeApi } from "./fakeApi";

test("a manager sees their pages, and the shop-wide ones only with the permission", async ({
  page,
  isMobile,
}) => {
  await fakeApi(page, {
    role: { name: "Manager", permissions: ["report.view", "user.manage", "stock.receive"] },
  });
  await page.goto("/");
  if (isMobile) await page.getByRole("button", { name: "Menu" }).click();
  const menu = page.getByRole("navigation", { name: "Main navigation" }).last();

  await expect(menu.getByText("Staff")).toBeVisible();
  await expect(menu.getByText("Receiving")).toBeVisible();
  await expect(menu.getByText("Audit log")).toHaveCount(0);
  await expect(menu.getByText("Business")).toHaveCount(0);
  await expect(page.getByText("Manager", { exact: true }).last()).toBeVisible();
});

test("a page the role doesn't include says so, with the way back", async ({ page }) => {
  await fakeApi(page, { role: { name: "Cashier", permissions: ["sale.create"] } });
  await page.goto("/onboarding");

  await expect(page.getByRole("heading", { level: 1 })).toHaveText("This page isn't for you");
  await expect(page.getByText("tenant.settings")).toBeVisible();
  await page.getByRole("link", { name: "Back to the dashboard" }).click();
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Dashboard");
});
