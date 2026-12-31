// A-22 Categories & brands in a real browser, on the production build (CATL-01).
import { fileURLToPath } from "node:url";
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
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Products");
  await page.getByRole("link", { name: "Categories & brands" }).click();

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
  await page
    .getByRole("dialog", { name: "Change unit" })
    .getByRole("button", { name: "Cancel" })
    .click();

  const pack = list.getByRole("listitem").filter({ hasText: /^Pack/ });
  await pack.getByRole("button", { name: "Archive" }).click();
  await expect(pack).toContainText("Archived");
});

test("a manager adds a product with its first SKU and gives it a pack (A-20, A-21)", async ({
  page,
}) => {
  await fakeApi(page);
  await page.goto("/products");
  await expect(page.getByRole("list", { name: "Products" })).toContainText("Panadol 500mg");

  await page.getByRole("link", { name: "Add product" }).click();
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("New product");
  await page.getByLabel("Name in English").fill("Samaposha");
  await page.getByLabel("Category").selectOption({ label: "Grocery" });
  await page.getByLabel("Tax rate").selectOption({ label: "VAT exempt" });
  await page.getByLabel("SKU code").fill("SAM-200");
  await page.getByLabel("Variant").fill("200 g");
  await page.getByLabel("Counted in", { exact: true }).selectOption({ label: "Piece" });
  await page.getByRole("button", { name: "Create product" }).click();

  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Product");
  const packs = page.getByRole("list", { name: "Packs of SAM-200" });
  await page.getByRole("button", { name: "Add pack" }).click();
  await packs.getByLabel("Pack unit").selectOption({ label: "Box" });
  await packs.getByLabel("Holds").fill("24");
  await page.getByRole("button", { name: "Save packs" }).click();
  await expect(page.getByText("Packs of SAM-200 saved").first()).toBeVisible();
});

test("a manager adds a loose variant sold by weight (A-21)", async ({ page }) => {
  await fakeApi(page);
  await page.goto("/products/p-rice");
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Product");

  await page.getByRole("button", { name: "Add variant" }).click();
  const add = page.getByRole("dialog", { name: "Add variant" });
  await add.getByLabel("SKU code").fill("RICE-5KG");
  await add.getByLabel("Variant").fill("5 kg bag");
  await add.getByLabel("Counted in", { exact: true }).selectOption({ label: "Piece" });
  await add.getByLabel("Reorder level").fill("10");
  await add.getByRole("button", { name: "Add variant" }).click();

  const bag = page.getByRole("listitem", { name: "RICE-5KG" });
  await expect(bag).toContainText("5 kg bag");
  await expect(bag).toContainText("Reorder at 10 pcs");
  await expect(page.getByRole("listitem", { name: "RICE-SMB" })).toBeVisible();
});

test("a manager scans a barcode onto a box and removes an old one (A-21)", async ({ page }) => {
  await fakeApi(page);
  await page.goto("/products/p-panadol");
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Product");

  await page.getByRole("button", { name: "Add barcode · PAN-500" }).click();
  const add = page.getByRole("dialog", { name: "Add barcode · PAN-500" });
  await add.getByLabel("Barcode").fill("14791234567898");
  await expect(add.getByLabel("Type")).toHaveValue("GS1_DM");
  await add.getByLabel("On").selectOption({ label: "1 Box = 10 Strip" });
  await add.getByRole("button", { name: "Add barcode" }).click();

  const sku = page.getByRole("listitem", { name: "PAN-500" });
  await expect(sku).toContainText("14791234567898");
  await expect(sku).toContainText("Box pack");
  await sku.getByRole("button", { name: "Remove barcode 4790123456780" }).click();
  await expect(sku).not.toContainText("4790123456780");
});

test("a manager adds a photo of the pack and removes it (A-21, CATL-08)", async ({ page }) => {
  await fakeApi(page);
  await page.goto("/products/p-panadol");
  await expect(page.getByText("No image yet")).toBeVisible();

  await page
    .getByLabel("Choose an image file")
    .setInputFiles(fileURLToPath(new URL("./pack.png", import.meta.url)));

  const photo = page.getByRole("img", { name: /^Photo of / });
  await expect(photo).toBeVisible();
  await expect.poll(() => photo.evaluate((img: HTMLImageElement) => img.naturalWidth)).toBe(640);
  await page.getByRole("button", { name: "Remove the image" }).click();
  await expect(page.getByText("No image yet")).toBeVisible();
});

test("a cashier is told the page isn't for them", async ({ page }) => {
  await fakeApi(page, { role: { name: "Cashier", permissions: ["sale.create"] } });
  await page.goto("/products/categories");

  await expect(page.getByRole("heading", { name: "This page isn't for you" })).toBeVisible();
});
