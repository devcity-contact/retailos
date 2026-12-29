// A-82 Staff in a real browser, on the production build (ADMA-07).
import { expect, test } from "@playwright/test";
import { fakeApi } from "./fakeApi";

test("an owner adds a register-only person and sets their PIN", async ({ page, isMobile }) => {
  await fakeApi(page);
  await page.goto("/");
  if (isMobile) await page.getByRole("button", { name: "Menu" }).click();
  await page.getByRole("link", { name: "Staff" }).last().click();

  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Staff");
  await expect(page.getByRole("button", { name: /Sachini Kumari/ })).toContainText(
    "Owner · All branches",
  );

  await page.getByRole("button", { name: "Add staff" }).click();
  const add = page.getByRole("dialog", { name: "Add staff" });
  await add.getByLabel("Full name").fill("Dilani Fernando");
  await add.getByRole("button", { name: "Add staff" }).click();

  const pin = page.getByRole("dialog", { name: "Set a PIN for Dilani Fernando" });
  await pin.getByLabel("New PIN").fill("5831");
  await pin.getByRole("button", { name: "Set PIN" }).click();
  await expect(page.getByText("New PIN set for Dilani Fernando", { exact: true })).toBeVisible();
  await expect(page.getByRole("button", { name: /Dilani Fernando/ })).toBeVisible();

  await page.getByRole("tab", { name: "Roles & permissions" }).click();
  await expect(page.getByRole("row", { name: /Manage staff/ })).toBeVisible();
});

test("someone without user.manage is told the page isn't for them", async ({ page }) => {
  await fakeApi(page, { role: { name: "Accountant", permissions: ["report.view"] } });
  await page.goto("/settings/users");

  await expect(page.getByRole("heading", { name: "This page isn't for you" })).toBeVisible();
});

test("an owner invites someone by e-mail, and the list shows them as invited", async ({ page }) => {
  await fakeApi(page);
  await page.goto("/settings/users");

  await page.getByRole("button", { name: "Add staff" }).click();
  const add = page.getByRole("dialog", { name: "Add staff" });
  await add.getByLabel("Full name").fill("Ruwan Perera");
  await add.getByLabel("E-mail (optional)").fill("ruwan@example.lk");
  await add.getByRole("button", { name: "Add staff" }).click();

  await expect(
    page.getByText("Ruwan Perera invited: a link to choose a password is on its way", {
      exact: true,
    }),
  ).toBeVisible();
  await expect(page.getByRole("button", { name: /Ruwan Perera/ })).toContainText("Invited");
});
