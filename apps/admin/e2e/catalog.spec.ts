// A-22 Categories & brands in a real browser, on the production build (CATL-01).
import { expect, test } from "@playwright/test";
import { fakeApi } from "./fakeApi";

test("a manager adds a subcategory, reorders the register's buttons and adds a brand", async ({
  page,
  isMobile,
}) => {
  await fakeApi(page);
  await page.goto("/");
  if (isMobile) await page.getByRole("button", { name: "Menu" }).click();
  await page.getByRole("link", { name: "Products" }).last().click();

  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Categories & brands");
  await expect(page.getByRole("button", { name: /^Pharmacy/ })).toHaveAttribute(
    "aria-pressed",
    "true",
  );

  await page.getByRole("button", { name: "Add subcategory" }).click();
  const add = page.getByRole("dialog", { name: "Add subcategory" });
  await expect(add.getByLabel("Where it goes")).toHaveValue("c-pharmacy");
  await add.getByLabel("Name").fill("Baby care");
  await add.getByRole("button", { name: "Add subcategory" }).click();
  await expect(page.getByRole("list", { name: "Subcategories" })).toContainText("Baby care");

  await page.getByRole("button", { name: "Move Dairy up" }).click();
  const preview = page.getByRole("list", { name: "Register preview" });
  await expect(preview.getByRole("listitem")).toHaveText(["All", "Pharmacy", "Dairy", "Grocery"]);

  await page.getByRole("tab", { name: "Brands" }).click();
  await page.getByRole("button", { name: "Add brand" }).click();
  const brand = page.getByRole("dialog", { name: "Add brand" });
  await brand.getByLabel("Name").fill("anchor");
  await brand.getByRole("button", { name: "Add brand" }).click();
  await expect(brand.getByText("This name is already in use")).toBeVisible();
  await brand.getByLabel("Name").fill("Munchee");
  await brand.getByRole("button", { name: "Add brand" }).click();
  await expect(page.getByRole("list", { name: "Brands" })).toContainText("Munchee");
});

test("a manager adds a unit and archives one nothing is kept in (A-24)", async ({ page }) => {
  await fakeApi(page);
  await page.goto("/products/categories");
  await page.getByRole("link", { name: "Units" }).click();
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Units");

  await page.getByRole("button", { name: "Add unit" }).click();
  const add = page.getByRole("dialog", { name: "Add unit" });
  await add.getByLabel("Name").fill("Litre");
  await add.getByLabel("Symbol").fill("L");
  await add.getByLabel("How it's counted").selectOption({ label: "Up to 3 decimals (1.250)" });
  await add.getByRole("button", { name: "Add unit" }).click();
  const list = page.getByRole("list", { name: "Units" });
  await expect(list).toContainText("Litre");

  await page.getByRole("button", { name: "Change Strip" }).click();
  await expect(
    page.getByRole("dialog", { name: "Change unit" }).getByLabel("How it's counted"),
  ).toBeDisabled();
  await page.keyboard.press("Escape");

  const pack = list.getByRole("listitem").filter({ hasText: /^Pack/ });
  await pack.getByRole("button", { name: "Archive" }).click();
  await expect(pack).toContainText("Archived");
});

test("a cashier is told the page isn't for them", async ({ page }) => {
  await fakeApi(page, { role: { name: "Cashier", permissions: ["sale.create"] } });
  await page.goto("/products/categories");

  await expect(page.getByRole("heading", { name: "This page isn't for you" })).toBeVisible();
});
