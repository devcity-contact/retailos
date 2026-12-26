// A-80 Business profile in a real browser, on the production build (ADMA-05).
import { expect, test } from "@playwright/test";
import { fakeApi } from "./fakeApi";

test("an owner opens the business profile from the menu and saves it", async ({
  page,
  isMobile,
}) => {
  await fakeApi(page);
  await page.goto("/");
  if (isMobile) await page.getByRole("button", { name: "Menu" }).click();
  await page.getByRole("link", { name: "Business" }).last().click();

  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Business");
  await expect(page.getByLabel("Business name")).toHaveValue("Galle Fort Books");
  await expect(page.getByText("2 of 5")).toBeVisible();

  await page.getByLabel("Phone").fill("0912234567");
  await page.getByRole("button", { name: "Save" }).click();
  await expect(page.getByText("Business profile saved", { exact: true })).toBeVisible();
});

test("someone else is told the page isn't for them", async ({ page }) => {
  await fakeApi(page, { role: { name: "Manager", permissions: ["report.view"] } });
  await page.goto("/settings/business");

  await expect(page.getByRole("heading", { name: "This page isn't for you" })).toBeVisible();
});
