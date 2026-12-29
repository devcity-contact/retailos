// When the server refuses, fails or can't be reached, the screens say so and keep what was typed,
// in a real browser on the production build (ADMA-12).
import { expect, test, type Page } from "@playwright/test";
import { fakeApi, type Answer } from "./fakeApi";

const problem = (status: number, code: string, title: string, detail?: string): Answer => ({
  status,
  problem: true,
  body: { title, status, code, ...(detail ? { detail } : {}), requestId: "req-7f3a9c" },
});

async function openBusiness(page: Page, isMobile: boolean) {
  await page.goto("/");
  if (isMobile) await page.getByRole("button", { name: "Menu" }).click();
  await page.getByRole("link", { name: "Business" }).last().click();
  await expect(page.getByLabel("Business name")).toHaveValue("Galle Fort Books");
}

test("a wrong current password is refused, and the new one stays typed", async ({ page }) => {
  await fakeApi(page, {
    answers: ({ method, path }) =>
      method === "PUT" && path === "/api/v1/me/password"
        ? problem(400, "AUTH-016", "The current password isn't right")
        : undefined,
  });
  await page.goto("/account");

  const password = page.getByRole("region", { name: "Password" });
  await password.getByLabel("Current password").fill("Not my password 1");
  await password.getByLabel("New password").fill("Adam's Peak before dawn 9");
  await password.getByLabel("Type it again").fill("Adam's Peak before dawn 9");
  await password.getByRole("button", { name: "Change password" }).click();

  await expect(password.getByRole("alert")).toContainText("The current password isn't right");
  await expect(password.getByLabel("New password")).toHaveValue("Adam's Peak before dawn 9");
});

test("a server failure on save shows the reference to quote to support", async ({
  page,
  isMobile,
}) => {
  await fakeApi(page, {
    answers: ({ method, path }) =>
      method === "PUT" && path === "/api/v1/tenant"
        ? problem(500, "SYS-001", "Something went wrong on our side")
        : undefined,
  });
  await openBusiness(page, isMobile);

  await page.getByLabel("Phone").fill("0912234567");
  await page.getByRole("button", { name: "Save" }).click();

  const error = page.getByRole("alert").filter({ hasText: "Something went wrong on our side" });
  await expect(error).toContainText("Reference: req-7f3a9c");
  await expect(page.getByLabel("Phone")).toHaveValue("0912234567");
});

test("a lost connection on save says so, and saving again works", async ({ page, isMobile }) => {
  let online = false;
  await fakeApi(page, {
    answers: ({ method, path }) =>
      !online && method === "PUT" && path === "/api/v1/tenant" ? "offline" : undefined,
  });
  await openBusiness(page, isMobile);

  await page.getByLabel("Phone").fill("0912234567");
  await page.getByRole("button", { name: "Save" }).click();
  await expect(page.getByRole("alert").filter({ hasText: "Can't reach the server" })).toBeVisible();

  online = true;
  await page.getByRole("button", { name: "Save" }).click();
  await expect(page.getByText("Business profile saved", { exact: true })).toBeVisible();
});
