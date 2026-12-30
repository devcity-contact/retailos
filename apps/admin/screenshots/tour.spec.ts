// The back office's user stories, step by step, as pictures for the User guide (ADMA-01 to
// ADMA-11, CATL-01 to CATL-04). Each test is one story; each shot() is one numbered step in ../Doc/user-guide.html.
// Names are <screen>-<step>-<what>, e.g. a05-1-create-shop.
import { fileURLToPath } from "node:url";
import { expect, test, type Page } from "@playwright/test";
import { fakeApi } from "../e2e/fakeApi";
import { shot } from "./shot";

const heading = (page: Page) => page.getByRole("heading", { level: 1 });
const step = (page: Page) => page.getByRole("heading", { level: 2 });

test("creating your shop (A-05)", async ({ page }) => {
  await fakeApi(page, { signedIn: false, setupDone: false });
  await page.goto("/login");
  await expect(heading(page)).toHaveText("Sign in to the back office");
  await shot(page, "a05-1-sign-in-create-link");

  await page.getByRole("link", { name: "Create your shop" }).click();
  await expect(heading(page)).toHaveText("Create your shop");
  await page.getByLabel("Business name").fill("Galle Fort Books");
  await page.getByLabel("Your name").fill("Nadeesha Silva");
  await page.getByLabel("Work e-mail").fill("nadeesha@example.lk");
  await page.getByLabel("Choose a password").fill("Galle fort at sunset 99");
  await page.getByLabel("Type it again").fill("Galle fort at sunset 99");
  await page.getByLabel("First branch name").fill("Galle Fort");
  await shot(page, "a05-2-create-shop-form");

  await page.getByRole("button", { name: "Create my shop" }).click();
  await expect(heading(page)).toHaveText("Check your e-mail");
  await shot(page, "a05-3-check-email");

  await page.goto("/confirm-email#token=e2e-confirm");
  await expect(page.getByRole("status")).toContainText("Your e-mail is confirmed");
  await shot(page, "a05-4-email-confirmed");
});

test("turning on two-step sign-in (A-02)", async ({ page }) => {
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
            user: { id: "u", fullName: "Nadeesha Silva", email: "nadeesha@example.lk" },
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
  await page.getByLabel("Work e-mail").fill("nadeesha@example.lk");
  await page.getByLabel("Password").fill("Galle fort at sunset 99");
  await shot(page, "a01-1-sign-in-filled");
  await page.getByRole("button", { name: "Continue" }).click();

  await expect(heading(page)).toHaveText("Turn on two-step sign-in");
  await page.getByLabel("Code from the app").fill("123456");
  await shot(page, "a02-1-turn-on-qr");
  await page.getByRole("button", { name: "Verify", exact: true }).click();

  await expect(heading(page)).toHaveText("Save your recovery codes");
  await page.getByLabel("I have saved these codes").check();
  await shot(page, "a02-2-recovery-codes");
  await page.getByRole("button", { name: "Finish and sign in" }).click();

  await expect(page.getByRole("status")).toContainText("Two-step sign-in is on");
  await page.getByLabel("Password").fill("Galle fort at sunset 99");
  await page.getByRole("button", { name: "Continue" }).click();
  await expect(heading(page)).toHaveText("Two-step sign-in");
  await page.getByLabel("Code").fill("654 321");
  await shot(page, "a02-3-code-step");
});

test("setting up your shop (A-05 wizard)", async ({ page }) => {
  await fakeApi(page, { setupDone: false });
  await page.goto("/onboarding");
  await expect(step(page)).toHaveText("Tell us about the business");
  await page.getByRole("radio", { name: /General retail/ }).check();
  await shot(page, "a05-5-wizard-business");
  await page.getByRole("button", { name: "Continue" }).click();

  await expect(step(page)).toHaveText("VAT");
  await shot(page, "a05-6-wizard-vat");
  await page.getByRole("button", { name: "Continue" }).click();

  await expect(step(page)).toHaveText("Your first branch");
  await shot(page, "a05-7-wizard-branch");
  await page.getByRole("button", { name: "Continue" }).click();

  await expect(step(page)).toHaveText("Your first register");
  await page.getByRole("button", { name: "Add the register" }).click();
  await expect(page.getByText("K7QM-3XZP-9WTB")).toBeVisible();
  await shot(page, "a05-8-wizard-register-code");
  await page.getByRole("button", { name: "Continue" }).click();

  await expect(step(page)).toHaveText("Products");
  await page.getByRole("button", { name: "Continue" }).click();
  await expect(step(page)).toHaveText("Invite your staff");
  await expect(page.getByRole("button", { name: "Products · skipped" })).toBeVisible();
  await shot(page, "a05-9-wizard-staff");
  await page.getByRole("button", { name: "Skip for now" }).click();

  await expect(page.getByRole("heading", { name: "Your shop is set up" })).toBeVisible();
  await shot(page, "a05-10-wizard-done");
});

test("forgot password and invitations (A-03)", async ({ page }) => {
  await fakeApi(page, { signedIn: false });
  await page.goto("/login");
  await page.getByRole("link", { name: "Forgot password?" }).click();
  await expect(heading(page)).toHaveText("Reset your password");
  await page.getByLabel("Work e-mail").fill("nadeesha@example.lk");
  await shot(page, "a03-1-forgot");
  await page.getByRole("button", { name: "Send reset link" }).click();
  await expect(heading(page)).toHaveText("Check your e-mail");

  await page.goto("/reset-password#token=e2e-reset");
  await expect(heading(page)).toHaveText("Choose a new password");
  await page.getByLabel("New password").fill("Tea leaves at 4 in Kandy");
  await page.getByLabel("Type it again").fill("Tea leaves at 4 in Kandy");
  await shot(page, "a03-2-new-password");

  await page.goto("/accept-invitation#token=e2e-invite");
  await expect(heading(page)).toHaveText("Join your shop on RetailOS");
  await page.getByLabel("Choose a password").fill("Galle fort at sunset 99");
  await page.getByLabel("Type it again").fill("Galle fort at sunset 99");
  await shot(page, "a03-3-accept-invitation");
});

test("the back office and your role (shell, ADMA-04)", async ({ page }) => {
  await fakeApi(page);
  await page.goto("/");
  await expect(heading(page)).toHaveText("Dashboard");
  await shot(page, "shell-1-dashboard");
});

test("a page that isn't for you (ADMA-04)", async ({ page }) => {
  await fakeApi(page, { role: { name: "Cashier", permissions: ["sale.create"] } });
  await page.goto("/settings/business");
  await expect(page.getByRole("heading", { name: "This page isn't for you" })).toBeVisible();
  await shot(page, "shell-2-not-for-you");
});

test("your business profile (A-80)", async ({ page }) => {
  await fakeApi(page);
  await page.goto("/settings/business");
  await expect(heading(page)).toHaveText("Business");
  await shot(page, "a80-1-business");
});

test("branches and registers (A-81)", async ({ page }) => {
  await fakeApi(page);
  await page.goto("/settings/branches");
  await expect(heading(page)).toHaveText("Branches");
  await shot(page, "a81-1-branches");

  await page.getByRole("button", { name: "Add a register" }).click();
  const add = page.getByRole("dialog", { name: "Add a register" });
  await expect(add.getByLabel("Register code")).toHaveValue("R01");
  await add.getByLabel("Name (optional)").fill("Front counter");
  await shot(page, "a81-2-add-register");
  await add.getByRole("button", { name: "Add a register" }).click();

  const enroll = page.getByRole("dialog", { name: "Enroll a device" });
  await expect(enroll.getByText("K7QM-3XZP-9WTB")).toBeVisible();
  await shot(page, "a81-3-enrollment-code");
});

test("products (A-20, A-21)", async ({ page }) => {
  await fakeApi(page);
  await page.goto("/products");
  await expect(heading(page)).toHaveText("Products");
  await expect(page.getByRole("list", { name: "Products" })).toContainText("Panadol 500mg");
  await expect(page.getByRole("list", { name: "Products" })).toContainText(
    "Pharmacy › Pain relief",
  );
  await shot(page, "a20-1-products");

  await page.getByRole("link", { name: "Add product" }).click();
  await page.getByLabel("Name in English").fill("Samaposha");
  await page.getByLabel("Name in Sinhala").fill("සමපෝෂ");
  await page.getByLabel("Category").selectOption({ label: "Grocery" });
  await page.getByLabel("Brand").selectOption({ label: "Maliban" });
  await page.getByLabel("Tax rate").selectOption({ label: "VAT exempt" });
  await page.getByLabel("SKU code").fill("SAM-200");
  await page.getByLabel("Variant").fill("200 g");
  await page.getByLabel("Counted in", { exact: true }).selectOption({ label: "Piece" });
  await page.getByRole("textbox", { name: "Barcode" }).fill("4795550001114");
  await shot(page, "a21-1-new-product");
  await page.getByRole("button", { name: "Create product" }).click();
  await expect(heading(page)).toHaveText("Product");

  await page.getByRole("button", { name: "Add pack" }).click();
  const packs = page.getByRole("list", { name: "Packs of SAM-200" });
  await packs.getByLabel("Pack unit").selectOption({ label: "Box" });
  await packs.getByLabel("Holds").fill("24");
  await page.getByRole("button", { name: "Save packs" }).click();
  await expect(page.getByText("Packs of SAM-200 saved").first()).toBeVisible();
  await page.addStyleTag({ content: "[data-swipe-direction] { display: none !important; }" });
  await page.getByRole("region", { name: "SKUs" }).scrollIntoViewIfNeeded();
  await shot(page, "a21-2-sku-packs");

  await page.goto("/products/p-rice");
  await page.getByRole("button", { name: "Add variant" }).click();
  const variant = page.getByRole("dialog", { name: "Add variant" });
  await variant.getByLabel("SKU code").fill("RICE-LOOSE");
  await variant.getByLabel("Variant").fill("Loose");
  await variant.getByLabel("Counted in", { exact: true }).selectOption({ label: "Kilogram" });
  await variant.getByLabel("Sold by weight").check();
  await variant.getByLabel("Reorder level").fill("25");
  await shot(page, "a21-3-add-variant");
  await variant.getByRole("button", { name: "Add variant" }).click();
  await expect(page.getByRole("listitem", { name: "RICE-LOOSE" })).toContainText("Sold by weight");
  await page.addStyleTag({ content: "[data-swipe-direction] { display: none !important; }" });
  await page.getByRole("region", { name: "SKUs" }).scrollIntoViewIfNeeded();
  await shot(page, "a21-4-variants");

  await page.goto("/products/p-panadol");
  await page.getByRole("button", { name: "Add barcode · PAN-500" }).click();
  const barcode = page.getByRole("dialog", { name: "Add barcode · PAN-500" });
  await barcode.getByLabel("Barcode").fill("14791234567898");
  await barcode.getByLabel("On").selectOption({ label: "1 Box = 10 Strip" });
  await shot(page, "a21-5-add-barcode");
  await barcode.getByRole("button", { name: "Add barcode" }).click();
  await expect(page.getByRole("listitem", { name: "PAN-500" })).toContainText("Box pack");
  await page.addStyleTag({ content: "[data-swipe-direction] { display: none !important; }" });
  await page.getByRole("region", { name: "SKUs" }).scrollIntoViewIfNeeded();
  await shot(page, "a21-6-barcodes");

  // CATL-06: a medicine's whole 2D code scanned; only its GTIN is kept.
  await page.getByRole("button", { name: "Add barcode · PAN-500" }).click();
  await barcode
    .getByRole("textbox", { name: "Barcode" })
    .fill("(01)09501101020917(17)270930(10)A123");
  await expect(barcode.getByLabel("Type")).toHaveValue("GS1_DM");
  await shot(page, "a21-7-scan-2d-code");
  await barcode.getByRole("button", { name: "Add barcode" }).click();
  await expect(page.getByRole("listitem", { name: "PAN-500" })).toContainText("09501101020917");

  // CATL-08: a photo of the pack, kept at up to 1024 pixels.
  await page
    .getByLabel("Choose an image file")
    .setInputFiles(fileURLToPath(new URL("../e2e/pack.png", import.meta.url)));
  await expect(page.getByRole("img", { name: /^Photo of / })).toBeVisible();
  await page.addStyleTag({ content: "[data-swipe-direction] { display: none !important; }" });
  await page
    .getByRole("img", { name: /^Photo of / })
    .evaluate((photo) => photo.scrollIntoView({ block: "center" }));
  await shot(page, "a21-8-product-image");
});

test("categories and brands (A-22)", async ({ page }) => {
  await fakeApi(page);
  await page.goto("/products/categories");
  await expect(heading(page)).toHaveText("Categories & brands");
  await expect(page.getByRole("button", { name: /^Pharmacy/ })).toBeVisible();
  await shot(page, "a22-1-categories");

  await page.getByRole("button", { name: "Add subcategory" }).click();
  const add = page.getByRole("dialog", { name: "Add subcategory" });
  await add.getByLabel("Name").fill("Baby care");
  // The swatch is the radio's label: click it, as a person does.
  await add.getByRole("radio", { name: "Pink" }).locator("..").click();
  await shot(page, "a22-2-add-subcategory");
  await add.getByRole("button", { name: "Add subcategory" }).click();
  await expect(page.getByRole("list", { name: "Subcategories" })).toContainText("Baby care");

  await page.getByRole("button", { name: /^Dairy/ }).click();
  await page.getByRole("radio", { name: "Yellow" }).locator("..").click();
  await page.getByRole("button", { name: "Save" }).click();
  await expect(page.getByText("Dairy saved")).toBeVisible();
  await page.getByRole("button", { name: "Move Dairy up" }).click();
  await expect(
    page.getByRole("list", { name: "Register preview" }).getByRole("listitem"),
  ).toHaveText(["All", "Pharmacy", "Dairy", "Grocery"]);
  // Toasts wait for the window's focus to close, which a headless one never has: hide them, so
  // they don't cover the preview.
  await page.addStyleTag({ content: "[data-swipe-direction] { display: none !important; }" });
  await page.getByRole("region", { name: "Register preview" }).scrollIntoViewIfNeeded();
  await shot(page, "a22-3-order-and-colour");

  await page.getByRole("tab", { name: "Brands" }).click();
  await page.getByRole("button", { name: "Add brand" }).click();
  const brand = page.getByRole("dialog", { name: "Add brand" });
  await brand.getByLabel("Name").fill("anchor");
  await brand.getByRole("button", { name: "Add brand" }).click();
  await expect(brand.getByText("This name is already in use")).toBeVisible();
  await shot(page, "a22-4-brand-name-taken");
  await brand.getByLabel("Name").fill("Munchee");
  await brand.getByRole("button", { name: "Add brand" }).click();
  await expect(page.getByRole("list", { name: "Brands" })).toContainText("Munchee");
  await shot(page, "a22-5-brands");
});

test("units (A-24)", async ({ page }) => {
  await fakeApi(page);
  await page.goto("/products/units");
  await expect(heading(page)).toHaveText("Units");
  await expect(page.getByRole("list", { name: "Units" })).toContainText("Kilogram");
  await shot(page, "a24-1-units");

  await page.getByRole("button", { name: "Add unit" }).click();
  const add = page.getByRole("dialog", { name: "Add unit" });
  await add.getByLabel("Name").fill("Litre");
  await add.getByLabel("Symbol").fill("L");
  await add.getByLabel("How it's counted").selectOption({ label: "Up to 3 decimals (1.250)" });
  await shot(page, "a24-2-add-unit");
  await add.getByRole("button", { name: "Add unit" }).click();
  await expect(page.getByRole("list", { name: "Units" })).toContainText("Litre");

  await page.getByRole("button", { name: "Change Strip" }).click();
  const change = page.getByRole("dialog", { name: "Change unit" });
  await expect(change.getByLabel("How it's counted")).toBeDisabled();
  await shot(page, "a24-3-unit-in-use");
});

test("devices (A-83)", async ({ page }) => {
  await fakeApi(page);
  await page.goto("/settings/devices");
  await expect(heading(page)).toHaveText("Devices");
  const details = page.getByRole("region", { name: "GAL01-R01" });
  await expect(details.getByText("Online").first()).toBeVisible();
  await shot(page, "a83-1-devices");

  await details.getByRole("button", { name: "Lock device" }).click();
  const dialog = page.getByRole("dialog", { name: "Lock GAL01-R01?" });
  await dialog.getByLabel("Reason").fill("Tablet stolen");
  await shot(page, "a83-2-lock");
  await dialog.getByRole("button", { name: "Lock device" }).click();
  await expect(details.getByRole("button", { name: "Unlock" })).toBeVisible();
  await shot(page, "a83-3-locked");
});

test("receipts (A-84)", async ({ page }) => {
  await fakeApi(page);
  await page.goto("/settings/receipts");
  await expect(heading(page)).toHaveText("Receipts");
  await page.getByLabel("QR code for an e-receipt").check();
  await expect(page.getByLabel("Sample receipt")).toContainText("Scan for e-receipt");
  await shot(page, "a84-1-receipts");
});

test("the audit log (A-87)", async ({ page }) => {
  await fakeApi(page);
  await page.goto("/settings/audit");
  await expect(heading(page)).toHaveText("Audit log");
  const entry = page.getByRole("button", { name: /You.*Branch changed/ });
  await entry.click();
  await expect(entry).toHaveAttribute("aria-expanded", "true");
  await shot(page, "a87-1-audit");
});

test("staff and roles (A-82)", async ({ page }) => {
  await fakeApi(page);
  await page.goto("/settings/users");
  await expect(heading(page)).toHaveText("Staff");
  await shot(page, "a82-1-staff");

  await page.getByRole("button", { name: "Add staff" }).click();
  const add = page.getByRole("dialog", { name: "Add staff" });
  await add.getByLabel("Full name").fill("Dilani Fernando");
  await shot(page, "a82-2-add-staff");
  await add.getByRole("button", { name: "Add staff" }).click();

  const pin = page.getByRole("dialog", { name: "Set a PIN for Dilani Fernando" });
  await pin.getByLabel("New PIN").fill("5831");
  await shot(page, "a82-3-set-pin");
  await pin.getByRole("button", { name: "Set PIN" }).click();
  await expect(page.getByText("New PIN set for Dilani Fernando", { exact: true })).toBeVisible();

  await page.getByRole("tab", { name: "Roles & permissions" }).click();
  await expect(page.getByRole("row", { name: /Manage staff/ })).toBeVisible();
  await shot(page, "a82-4-roles");
});

test("your profile (A-90)", async ({ page }) => {
  await fakeApi(page);
  await page.goto("/account");
  await expect(heading(page)).toHaveText("My profile");
  await shot(page, "a90-1-profile");
});
