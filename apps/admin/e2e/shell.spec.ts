// The admin shell in a real browser, on the production build (WEB-06, WEB-07).
import { expect, test, type Page } from "@playwright/test";
import { fakeApi } from "./fakeApi";

const title = (page: Page) => page.getByRole("heading", { level: 1 });

test.beforeEach(async ({ page }) => {
  // Signed in already: the refresh cookie and GET /api/v1/me answer (ADMA-01).
  await fakeApi(page);
  await page.goto("/");
  await expect(title(page)).toHaveText("Dashboard");
});

test("opens on the dashboard with the tab title", async ({ page }) => {
  await expect(page).toHaveTitle("Dashboard · RetailOS Admin");
});

test("keeps the language after a reload", async ({ page, isMobile }) => {
  if (isMobile) await page.getByRole("button", { name: "Menu" }).click();
  const kept = page.waitForRequest(
    (request) => request.method() === "PUT" && request.url().endsWith("/api/v1/me/language"),
  );
  const sinhala = page.getByRole("button", { name: "සිංහල" }).last();
  await sinhala.click();
  // Wait for the switch to take before closing the drawer: the open drawer hides the page from
  // screen readers (it is modal), and a reload mid-change would race the saved choice.
  await expect(sinhala).toHaveAttribute("aria-pressed", "true");
  await kept;
  if (isMobile) await page.keyboard.press("Escape");
  await expect(title(page)).toHaveText("උපකරණ පුවරුව");

  await page.reload();
  await expect(title(page)).toHaveText("උපකරණ පුවරුව");
  await expect(page.locator("html")).toHaveAttribute("lang", "si");
});

test("keeps the theme after a reload", async ({ page }) => {
  await page.getByRole("button", { name: "Switch to dark theme" }).click();
  await expect(page.locator("html")).toHaveAttribute("data-theme", "dark");

  await page.reload();
  await expect(page.locator("html")).toHaveAttribute("data-theme", "dark");
  await expect(page.getByRole("button", { name: "Switch to light theme" })).toBeVisible();
});

test("puts the branch in the URL", async ({ page, isMobile }) => {
  if (isMobile) await page.getByRole("button", { name: "Menu" }).click();
  await page.getByRole("combobox", { name: "Branch" }).selectOption("KDY01");
  await expect(page).toHaveURL(/\?branch=KDY01$/);
});

test("shows a not-found page, with a way back", async ({ page }) => {
  await page.goto("/no-such-page");
  await expect(page.getByRole("heading", { name: "Page not found" })).toBeVisible();
  await page.getByRole("link", { name: "Back to the dashboard" }).click();
  await expect(title(page)).toHaveText("Dashboard");
});

test("the component gallery isn't in the production build", async ({ page }) => {
  await page.goto("/dev/ui");
  await expect(page.getByRole("heading", { name: "Page not found" })).toBeVisible();
});

test.describe("desktop", () => {
  test.skip(({ isMobile }) => isMobile, "desktop layout");

  test("shows the sidebar and collapses it to a rail", async ({ page }) => {
    const sidebar = page.locator("aside");
    await expect(sidebar).toBeVisible();
    await expect(page.getByRole("link", { name: "Dashboard" })).toHaveAttribute(
      "data-status",
      "active",
    );
    expect((await sidebar.boundingBox())?.width).toBe(248);

    await page.getByRole("button", { name: "Collapse sidebar" }).click();
    await expect.poll(async () => (await sidebar.boundingBox())?.width).toBe(72);
  });
});

test.describe("phone", () => {
  test.skip(({ isMobile }) => !isMobile, "phone layout");

  test("hides the sidebar behind the menu drawer", async ({ page }) => {
    await expect(page.locator("aside")).toBeHidden();
    await page.getByRole("button", { name: "Menu" }).click();

    const drawer = page.getByRole("dialog", { name: "Main navigation" });
    await expect(drawer.getByRole("link", { name: "Dashboard" })).toBeVisible();
    await page.keyboard.press("Escape");
    await expect(drawer).toBeHidden();
    await expect(page.getByRole("button", { name: "Menu" })).toBeFocused();
  });
});
