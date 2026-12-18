// Signing in and out in a real browser, on the production build (ADMA-01, A-01, A-02).
import { expect, test, type Page } from "@playwright/test";
import { fakeApi } from "./fakeApi";

const heading = (page: Page) => page.getByRole("heading", { level: 1 });

test("someone signed out lands on sign-in, then goes where they were heading", async ({ page }) => {
  await fakeApi(page, { signedIn: false });
  await page.goto("/?branch=KDY01");
  await expect(heading(page)).toHaveText("Sign in to the back office");
  await expect(page).toHaveTitle("RetailOS Admin");

  await page.getByLabel("Work e-mail").fill("sachini@example.lk");
  await page.getByLabel("Password").fill("Galle fort at sunset 99");
  await page.getByRole("button", { name: "Continue" }).click();

  await expect(heading(page)).toHaveText("Dashboard");
  await expect(page).toHaveURL(/\/\?branch=KDY01$/);
});

test("a session survives a reload through the refresh cookie", async ({ page }) => {
  await fakeApi(page);
  await page.goto("/");
  await expect(heading(page)).toHaveText("Dashboard");

  await page.reload();
  await expect(heading(page)).toHaveText("Dashboard");
});

test("asks for the code from the app", async ({ page }) => {
  await fakeApi(page, {
    signedIn: false,
    login: (body) =>
      body["totpCode"] === "123456"
        ? undefined
        : {
            status: 401,
            problem: true,
            body: { title: "Two-step code needed", status: 401, code: "AUTH-004" },
          },
  });
  await page.goto("/login");
  await page.getByLabel("Work e-mail").fill("dilan@example.lk");
  await page.getByLabel("Password").fill("Galle fort at sunset 99");
  await page.getByRole("button", { name: "Continue" }).click();

  await expect(heading(page)).toHaveText("Two-step sign-in");
  await page.getByLabel("Code").fill("000 000");
  await page.getByRole("button", { name: "Verify and sign in" }).click();
  await expect(page.getByText(/The code doesn't match/)).toBeVisible();

  await page.getByLabel("Code").fill("123 456");
  await page.getByRole("button", { name: "Verify and sign in" }).click();
  await expect(heading(page)).toHaveText("Dashboard");
});

test("signing out shows sign-in again", async ({ page, isMobile }) => {
  await fakeApi(page);
  await page.goto("/");
  await expect(heading(page)).toHaveText("Dashboard");

  if (isMobile) await page.getByRole("button", { name: "Menu" }).click();
  await page.getByRole("button", { name: "Sign out" }).first().click();

  await expect(heading(page)).toHaveText("Sign in to the back office");
});

test("an owner without two-step sign-in sets it up, then signs in with a code", async ({
  page,
}) => {
  let twoStepOn = false;
  await fakeApi(page, {
    signedIn: false,
    login: (body) => {
      if (!twoStepOn) {
        twoStepOn = true;
        return {
          status: 200,
          body: {
            accessToken: "setup-only",
            expiresAt: new Date(Date.now() + 600_000).toISOString(),
            user: { id: "u", fullName: "Dilan", email: "dilan@example.lk" },
            tenantId: "t",
            branches: [],
            twoStepSetupRequired: true,
          },
        };
      }
      return body["totpCode"]
        ? undefined
        : {
            status: 401,
            problem: true,
            body: { title: "Code needed", status: 401, code: "AUTH-004" },
          };
    },
  });
  await page.goto("/login");
  await page.getByLabel("Work e-mail").fill("dilan@example.lk");
  await page.getByLabel("Password").fill("Galle fort at sunset 99");
  await page.getByRole("button", { name: "Continue" }).click();

  await expect(heading(page)).toHaveText("Turn on two-step sign-in");
  await expect(page.getByRole("img", { name: "QR code for your authenticator app" })).toBeVisible();
  await page.getByLabel("Code from the app").fill("123456");
  await page.getByRole("button", { name: "Verify", exact: true }).click();

  await expect(heading(page)).toHaveText("Save your recovery codes");
  await page.getByLabel("I have saved these codes").check();
  await page.getByRole("button", { name: "Finish and sign in" }).click();

  await expect(page.getByRole("status")).toContainText("Two-step sign-in is on");
  await expect(page.getByLabel("Work e-mail")).toHaveValue("dilan@example.lk");
  await page.getByLabel("Password").fill("Galle fort at sunset 99");
  await page.getByRole("button", { name: "Continue" }).click();
  await page.getByLabel("Code").fill("654321");
  await page.getByRole("button", { name: "Verify and sign in" }).click();
  await expect(heading(page)).toHaveText("Dashboard");
});
