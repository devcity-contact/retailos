// A-90 My profile in a real browser, on the production build (ADMA-11).
import { expect, test } from "@playwright/test";
import { fakeApi } from "./fakeApi";

test("a cashier opens their profile from the menu, changes the password and signs a phone out", async ({
  page,
  isMobile,
}) => {
  await fakeApi(page, { role: { name: "Cashier", permissions: ["sale.create"] } });
  await page.goto("/");
  if (isMobile) await page.getByRole("button", { name: "Menu" }).click();
  await page.getByRole("link", { name: "Sachini Kumari: my profile" }).last().click();

  await expect(page.getByRole("heading", { level: 1 })).toHaveText("My profile");

  const password = page.getByRole("region", { name: "Password" });
  await password.getByLabel("Current password").fill("Sigiriya rock at noon 7");
  await password.getByLabel("New password").fill("Adam's Peak before dawn 9");
  await password.getByLabel("Type it again").fill("Adam's Peak before dawn 9");
  await password.getByRole("button", { name: "Change password" }).click();
  await expect(
    page.getByText("Password changed: you're signed out everywhere else", { exact: true }),
  ).toBeVisible();

  const signIns = page.getByRole("region", { name: "Where you're signed in" });
  await expect(signIns.getByText("This browser")).toBeVisible();
  await signIns.getByRole("button", { name: "Sign out Chrome on Android" }).click();
  await expect(signIns.getByText("Chrome on Android")).toHaveCount(0);
});
