// A new shop from sign-up to its set-up wizard, in a real browser on the production build (ADMA-03).
import { expect, test, type Page } from "@playwright/test";
import { fakeApi } from "./fakeApi";

const heading = (page: Page) => page.getByRole("heading", { level: 1 });
const step = (page: Page) => page.getByRole("heading", { level: 2 });

test("signs up from sign-in, then confirms the e-mail from its link", async ({ page }) => {
  await fakeApi(page, { signedIn: false, setupDone: false });
  await page.goto("/login");
  await page.getByRole("link", { name: "Create your shop" }).click();
  await expect(heading(page)).toHaveText("Create your shop");

  await page.getByLabel("Business name").fill("Galle Fort Books");
  await page.getByLabel("Your name").fill("Nadeesha Silva");
  await page.getByLabel("Work e-mail").fill("nadeesha@example.lk");
  await page.getByLabel("Choose a password").fill("Galle fort at sunset 99");
  await page.getByLabel("Type it again").fill("Galle fort at sunset 99");
  await page.getByLabel("First branch name").fill("Galle Fort");
  await page.getByRole("button", { name: "Create my shop" }).click();
  await expect(heading(page)).toHaveText("Check your e-mail");
  // The backend is on localhost, as on a developer's PC: the e-mail is in Mailpit.
  await expect(page.getByRole("link", { name: "Open Mailpit" })).toHaveAttribute(
    "href",
    "http://localhost:8025",
  );

  await page.goto("/confirm-email#token=e2e-confirm");
  await expect(page.getByRole("status")).toContainText("Your e-mail is confirmed");
  await expect(page).toHaveURL(/\/login$/);
});

test("sign-in opens the wizard until setup is finished, and it can wait", async ({ page }) => {
  await fakeApi(page, { signedIn: false, setupDone: false });
  await page.goto("/login");
  await page.getByLabel("Work e-mail").fill("nadeesha@example.lk");
  await page.getByLabel("Password").fill("Galle fort at sunset 99");
  await page.getByRole("button", { name: "Continue" }).click();

  await expect(heading(page)).toHaveText("New shop setup");
  await expect(step(page)).toHaveText("Tell us about the business");
  await page.getByRole("radio", { name: /Pharmacy/ }).check();
  await page.getByRole("button", { name: "Continue" }).click();
  await expect(step(page)).toHaveText("VAT");

  await page.getByRole("link", { name: "Finish later" }).click();
  await expect(heading(page)).toHaveText("Dashboard");
  await expect(page.getByText("1 of 6 steps done.")).toBeVisible();
  await page.getByRole("link", { name: "Continue setup" }).click();
  await expect(step(page)).toHaveText("VAT");
});

test("a register gets its one-time enrollment code", async ({ page }) => {
  await fakeApi(page, { setupDone: false });
  await page.goto("/onboarding");
  for (const done of ["Tell us about the business", "VAT", "Your first branch"]) {
    await expect(step(page)).toHaveText(done);
    await page.getByRole("button", { name: "Continue" }).click();
  }
  await expect(step(page)).toHaveText("Your first register");
  await page.getByRole("button", { name: "Add the register" }).click();
  await expect(page.getByText("K7QM-3XZP-9WTB")).toBeVisible();
});

test("the staff step is skipped with one click of the mouse", async ({ page }) => {
  await fakeApi(page, { setupDone: false });
  await page.goto("/onboarding");
  for (const done of ["Tell us about the business", "VAT", "Your first branch"]) {
    await expect(step(page)).toHaveText(done);
    await page.getByRole("button", { name: "Continue" }).click();
  }
  await page.getByRole("button", { name: "Skip for now" }).click();
  await page.getByRole("button", { name: "Continue" }).click();
  await expect(step(page)).toHaveText("Invite your staff");
  await expect(page.getByLabel("Full name")).toBeFocused();

  // The empty name has the focus: leaving it for the click must not move the button.
  await page.getByRole("button", { name: "Skip for now" }).click();
  await expect(page.getByRole("heading", { name: "Your shop is set up" })).toBeVisible();
});
