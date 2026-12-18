// Forgot password, reset and invitation links in a real browser, on the production build (ADMA-02).
import { expect, test, type Page } from "@playwright/test";
import { fakeApi } from "./fakeApi";

const heading = (page: Page) => page.getByRole("heading", { level: 1 });

test.beforeEach(async ({ page }) => {
  await fakeApi(page, { signedIn: false });
});

test("asks for a reset link from sign-in", async ({ page }) => {
  await page.goto("/login");
  await page.getByRole("link", { name: "Forgot password?" }).click();
  await expect(heading(page)).toHaveText("Reset your password");

  await page.getByLabel("Work e-mail").fill("sachini@example.lk");
  await page.getByRole("button", { name: "Send reset link" }).click();

  await expect(heading(page)).toHaveText("Check your e-mail");
  await page.getByRole("button", { name: "Back to sign-in" }).click();
  await expect(heading(page)).toHaveText("Sign in to the back office");
});

test("a reset link takes its token off the address bar, then sets the password", async ({
  page,
}) => {
  await page.goto("/reset-password#token=e2e-reset");
  await expect(heading(page)).toHaveText("Choose a new password");
  await expect(page).toHaveURL(/\/reset-password$/);

  await page.getByLabel("New password").fill("Tea leaves at 4 in Kandy");
  await page.getByLabel("Type it again").fill("Tea leaves at 4 in Kandy");
  await page.getByRole("button", { name: "Save new password" }).click();

  await expect(heading(page)).toHaveText("Sign in to the back office");
  await expect(page.getByRole("status")).toContainText("Your password is changed");
});

test("an invitation link sets the first password", async ({ page }) => {
  await page.goto("/accept-invitation#token=e2e-invite");
  await expect(heading(page)).toHaveText("Join your shop on RetailOS");

  await page.getByLabel("Choose a password").fill("Galle fort at sunset 99");
  await page.getByLabel("Type it again").fill("Galle fort at sunset 99");
  await page.getByRole("button", { name: "Accept invitation" }).click();

  await expect(page.getByRole("status")).toContainText("Welcome!");
});
