// What the Categories & brands page reads and changes (CATL-01, A-22): the shop's two-level
// category tree, in the order of the register's category buttons, and its brands. Both are
// archived, never deleted, so products keep them; every change is from the version read (CORE-07).
import type { ApiComponents } from "@retailos/api-client";
import { useInfiniteQuery, useQuery } from "@tanstack/react-query";
import { api } from "../auth/api";
import { ifMatch } from "../onboarding/api";

export type Category = ApiComponents["schemas"]["CategoryView"];
export type Brand = ApiComponents["schemas"]["BrandView"];

export const catalogKeys = {
  categories: ["catalog", "categories"] as const,
  brands: ["catalog", "brands"] as const,
};

/** The register's quick-key colours (../Doc/ui-design.html, tile tokens), as stored: #RRGGBB. */
export const COLOURS = [
  { key: "blue", hex: "#3772FF" },
  { key: "green", hex: "#15803D" },
  { key: "orange", hex: "#C2410C" },
  { key: "purple", hex: "#6D4AFF" },
  { key: "pink", hex: "#D63A6E" },
  { key: "teal", hex: "#0F8B8D" },
  { key: "yellow", hex: "#B7791F" },
] as const;

/** Every category, archived ones too, in display order: each top-level one, then its own. */
export function useCategories() {
  return useQuery({
    queryKey: catalogKeys.categories,
    queryFn: async () =>
      (await api.GET("/api/v1/categories", { params: { query: { archived: true } } })).data ?? [],
  });
}

/** Every brand, archived ones too, by name. */
export function useBrands() {
  return useQuery({
    queryKey: catalogKeys.brands,
    queryFn: async () =>
      (await api.GET("/api/v1/brands", { params: { query: { archived: true } } })).data ?? [],
  });
}

export async function addCategory(category: {
  name: string;
  parentId: string;
  colour: string;
}): Promise<Category | null> {
  const { data } = await api.POST("/api/v1/categories", {
    body: {
      name: category.name,
      ...(category.parentId ? { parentId: category.parentId } : {}),
      ...(category.colour ? { colour: category.colour } : {}),
    },
  });
  return data ?? null;
}

/** Saves what a category becomes; a field left out keeps what it was. */
export async function saveCategory(
  category: Category,
  change: { name?: string; parentId?: string; colour?: string; archived?: boolean },
): Promise<Category | null> {
  const parentId = change.parentId ?? category.parentId ?? "";
  const colour = change.colour ?? category.colour ?? "";
  const { data } = await api.PUT("/api/v1/categories/{id}", {
    params: { path: { id: category.id ?? "" }, header: { "If-Match": ifMatch(category.version) } },
    body: {
      name: change.name ?? category.name ?? "",
      archived: change.archived ?? category.archived ?? false,
      ...(parentId ? { parentId } : {}),
      ...(colour ? { colour } : {}),
    },
  });
  return data ?? null;
}

/** The new order of the active categories under one parent ("" for the top level). */
export async function orderCategories(parentId: string, ids: string[]): Promise<void> {
  await api.PUT("/api/v1/categories/order", {
    body: { ids, ...(parentId ? { parentId } : {}) },
  });
}

export async function addBrand(name: string): Promise<Brand | null> {
  const { data } = await api.POST("/api/v1/brands", { body: { name } });
  return data ?? null;
}

export async function saveBrand(
  brand: Brand,
  change: { name?: string; archived?: boolean },
): Promise<Brand | null> {
  const { data } = await api.PUT("/api/v1/brands/{id}", {
    params: { path: { id: brand.id ?? "" }, header: { "If-Match": ifMatch(brand.version) } },
    body: {
      name: change.name ?? brand.name ?? "",
      archived: change.archived ?? brand.archived ?? false,
    },
  });
  return data ?? null;
}

/** The ids in a list with one of them moved by `by` places (−1 up, +1 down). */
export function moved(ids: readonly string[], id: string, by: number): string[] {
  const from = ids.indexOf(id);
  const to = from + by;
  if (from < 0 || to < 0 || to >= ids.length) return [...ids];
  const next = [...ids];
  next.splice(from, 1);
  next.splice(to, 0, id);
  return next;
}

// ---- Units (CATL-02, A-24) -------------------------------------------------------------------------

export type Unit = ApiComponents["schemas"]["UnitView"];

export const unitKeys = { units: ["catalog", "units"] as const };

/** Every unit, archived ones too, by name, each saying whether stock is kept in it. */
export function useUnits() {
  return useQuery({
    queryKey: unitKeys.units,
    queryFn: async () =>
      (await api.GET("/api/v1/units", { params: { query: { archived: true } } })).data ?? [],
  });
}

export async function addUnit(unit: {
  name: string;
  symbol: string;
  decimals: number;
}): Promise<Unit | null> {
  const { data } = await api.POST("/api/v1/units", { body: unit });
  return data ?? null;
}

/** Saves what a unit becomes; a field left out keeps what it was. */
export async function saveUnit(
  unit: Unit,
  change: { name?: string; symbol?: string; decimals?: number; archived?: boolean },
): Promise<Unit | null> {
  const { data } = await api.PUT("/api/v1/units/{id}", {
    params: { path: { id: unit.id ?? "" }, header: { "If-Match": ifMatch(unit.version) } },
    body: {
      name: change.name ?? unit.name ?? "",
      symbol: change.symbol ?? unit.symbol ?? "",
      decimals: change.decimals ?? unit.decimals ?? 0,
      archived: change.archived ?? unit.archived ?? false,
    },
  });
  return data ?? null;
}

/** 1.250 with `decimals` places: how a quantity in the unit looks. */
export const sample = (decimals: number) => (1.25).toFixed(decimals);

// ---- Products (CATL-03, A-20 and A-21) -------------------------------------------------------------

export type Product = ApiComponents["schemas"]["ProductView"];
export type ProductSummary = ApiComponents["schemas"]["ProductSummaryView"];
export type Sku = ApiComponents["schemas"]["SkuView"];
export type TaxRate = ApiComponents["schemas"]["TaxRateView"];
export type Packs = ApiComponents["schemas"]["ConversionsView"];

export const productKeys = {
  all: ["catalog", "products"] as const,
  list: (filter: ProductFilter) => ["catalog", "products", "list", filter] as const,
  one: (id: string) => ["catalog", "products", id] as const,
  packs: (skuId: string) => ["catalog", "skus", skuId, "packs"] as const,
  taxRates: ["tax", "rates"] as const,
};

export interface ProductFilter {
  q: string;
  categoryId: string;
  brandId: string;
  status: "ACTIVE" | "ARCHIVED";
}

const PAGE = 50;

/** One page of products after another, by name, as the filter narrows them. */
export function useProducts(filter: ProductFilter) {
  return useInfiniteQuery({
    queryKey: productKeys.list(filter),
    initialPageParam: undefined as string | undefined,
    queryFn: async ({ pageParam }) =>
      (
        await api.GET("/api/v1/products", {
          params: {
            query: {
              limit: PAGE,
              status: filter.status,
              ...(filter.q.trim() ? { q: filter.q.trim() } : {}),
              ...(filter.categoryId ? { categoryId: filter.categoryId } : {}),
              ...(filter.brandId ? { brandId: filter.brandId } : {}),
              ...(pageParam ? { cursor: pageParam } : {}),
            },
          },
        })
      ).data ?? { items: [], last: true },
    getNextPageParam: (page) => (page.last ? undefined : page.nextCursor),
  });
}

export function useProduct(id: string) {
  return useQuery({
    queryKey: productKeys.one(id),
    queryFn: async () =>
      (await api.GET("/api/v1/products/{id}", { params: { path: { id } } })).data ?? null,
  });
}

export function useTaxRates() {
  return useQuery({
    queryKey: productKeys.taxRates,
    queryFn: async () => (await api.GET("/api/v1/tax-rates")).data ?? [],
  });
}

/** What a person sets on a product; "" for an optional one left empty. */
export interface ProductDetails {
  name: string;
  nameSi: string;
  nameTa: string;
  categoryId: string;
  brandId: string;
  taxRateId: string;
  batchTracked: boolean;
}

const detailsBody = (d: ProductDetails) => ({
  name: d.name,
  categoryId: d.categoryId,
  taxRateId: d.taxRateId,
  batchTracked: d.batchTracked,
  ...(d.nameSi.trim() ? { nameSi: d.nameSi } : {}),
  ...(d.nameTa.trim() ? { nameTa: d.nameTa } : {}),
  ...(d.brandId ? { brandId: d.brandId } : {}),
});

export async function createProduct(
  details: ProductDetails,
  sku: {
    skuCode: string;
    variantLabel: string;
    baseUnitId: string;
    soldByWeight?: boolean;
    barcode?: string;
  },
): Promise<Product | null> {
  const { data } = await api.POST("/api/v1/products", {
    body: {
      ...detailsBody(details),
      sku: {
        skuCode: sku.skuCode,
        baseUnitId: sku.baseUnitId,
        ...(sku.soldByWeight ? { soldByWeight: true } : {}),
        ...(sku.variantLabel.trim() ? { variantLabel: sku.variantLabel } : {}),
        ...firstBarcode(sku.barcode),
      },
    },
  });
  return data ?? null;
}

/** Saves a product's details from the version read (CORE-07). */
export async function saveProduct(
  product: Product,
  details: ProductDetails,
): Promise<Product | null> {
  const { data } = await api.PUT("/api/v1/products/{id}", {
    params: { path: { id: product.id ?? "" }, header: { "If-Match": ifMatch(product.version) } },
    body: detailsBody(details),
  });
  return data ?? null;
}

export async function archiveProduct(product: Product, archived: boolean): Promise<Product | null> {
  const path = { params: { path: { id: product.id ?? "" } } };
  const { data } = archived
    ? await api.POST("/api/v1/products/{id}/archive", path)
    : await api.POST("/api/v1/products/{id}/restore", path);
  return data ?? null;
}

/** An SKU's packs, at the SKU's version. */
export function usePacks(skuId: string) {
  return useQuery({
    queryKey: productKeys.packs(skuId),
    queryFn: async () =>
      (await api.GET("/api/v1/skus/{id}/unit-conversions", { params: { path: { id: skuId } } }))
        .data ?? null,
  });
}

/** Replaces an SKU's packs, from the SKU's version read; factors are decimal strings (INV-03). */
export async function savePacks(
  packs: Packs,
  next: { unitId: string; factor: string }[],
): Promise<Packs | null> {
  const { data } = await api.PUT("/api/v1/skus/{id}/unit-conversions", {
    params: {
      path: { id: packs.skuId ?? "" },
      header: { "If-Match": ifMatch(packs.version) },
    },
    body: { packs: next },
  });
  return data ?? null;
}

/** "Pharmacy › Pain relief" for a subcategory, the name alone for a top-level one. */
export function categoryLabel(all: readonly Category[], id: string | undefined): string {
  const category = all.find((c) => c.id === id);
  if (!category) return "";
  const parent = all.find((c) => c.id === category.parentId);
  return parent ? `${parent.name} › ${category.name}` : (category.name ?? "");
}

/** A factor as a person reads it: "10.000" is 10, "2.500" is 2.5. */
export const plainFactor = (factor: string | undefined) =>
  (factor ?? "").includes(".") ? (factor ?? "").replace(/\.?0+$/, "") : (factor ?? "");

// ---- SKUs (CATL-04, A-21) --------------------------------------------------------------------------

/** What a person sets on an SKU; "" for an empty reorder level. Its unit never changes. */
export interface SkuDetails {
  skuCode: string;
  variantLabel: string;
  soldByWeight: boolean;
  reorderLevel: string;
}

const skuBody = (d: SkuDetails) => ({
  skuCode: d.skuCode,
  soldByWeight: d.soldByWeight,
  ...(d.variantLabel.trim() ? { variantLabel: d.variantLabel } : {}),
  ...(d.reorderLevel.trim() ? { reorderLevel: d.reorderLevel.trim() } : {}),
});

/** Adds a variant, with its first barcode if one is typed (CATL-05). */
export async function addSku(
  productId: string,
  baseUnitId: string,
  details: SkuDetails,
  barcode = "",
): Promise<Sku | null> {
  const { data } = await api.POST("/api/v1/products/{id}/skus", {
    params: { path: { id: productId } },
    body: { ...skuBody(details), baseUnitId, ...firstBarcode(barcode) },
  });
  return data ?? null;
}

/** Saves an SKU from the version read; a field left out keeps what it was. */
export async function saveSku(
  sku: Sku,
  change: Partial<SkuDetails> & { archived?: boolean },
): Promise<Sku | null> {
  const details: SkuDetails = {
    skuCode: change.skuCode ?? sku.skuCode ?? "",
    variantLabel: change.variantLabel ?? sku.variantLabel ?? "",
    soldByWeight: change.soldByWeight ?? sku.soldByWeight ?? false,
    reorderLevel: change.reorderLevel ?? plainFactor(sku.reorderLevel),
  };
  const { data } = await api.PUT("/api/v1/skus/{id}", {
    params: { path: { id: sku.id ?? "" }, header: { "If-Match": ifMatch(sku.version) } },
    body: { ...skuBody(details), archived: change.archived ?? sku.archived ?? false },
  });
  return data ?? null;
}

// ---- Barcodes (CATL-05, A-21) ----------------------------------------------------------------------

export type Barcode = ApiComponents["schemas"]["BarcodeView"];
export type BarcodeType = NonNullable<Barcode["type"]>;
export const BARCODE_TYPES: readonly BarcodeType[] = ["EAN13", "GS1_DM", "PLU", "INTERNAL"];

/**
 * Whether a scan is a whole GS1 element string, the server's rule (CATL-06): a symbology prefix
 * (]d2, ]Q3, ]C1, ]e0, ]J1), a group separator, a bracketed AI, or a GTIN with more after it. The
 * server keeps only its (01) GTIN when it is added as a GS1 2D code.
 */
export function isGs1ElementString(data: string): boolean {
  if (!data) return false;
  if (/^\](d2|Q3|C1|e0|J1)/.test(data) || data.includes("\u001d")) return true;
  const s = data.trim();
  return /^\(\d/.test(s) || /^01\d{14}./s.test(s);
}

/**
 * The likely type of a scanned or typed code: a whole GS1 2D code or 8 or 14 digits a GS1
 * GTIN, 12 or 13 digits an EAN-13 or UPC-A, up to 6 a scale PLU, anything else the shop's own
 * code. The server checks it (F-101).
 */
export function guessBarcodeType(code: string): BarcodeType {
  if (isGs1ElementString(code)) return "GS1_DM";
  const c = code.trim();
  if (!/^\d+$/.test(c)) return "INTERNAL";
  if (c.length === 12 || c.length === 13) return "EAN13";
  if (c.length === 8 || c.length === 14) return "GS1_DM";
  return c.length <= 6 ? "PLU" : "INTERNAL";
}

const firstBarcode = (code: string | undefined) =>
  code?.trim() ? { barcode: { code: code.trim(), type: guessBarcodeType(code) } } : {};

/** Adds a barcode to an SKU, on its base unit or one of its packs (unitId). */
export async function addBarcode(
  skuId: string,
  barcode: { code: string; type: BarcodeType; unitId: string },
): Promise<Barcode | null> {
  const { data } = await api.POST("/api/v1/skus/{id}/barcodes", {
    params: { path: { id: skuId } },
    body: {
      code: barcode.code.trim(),
      type: barcode.type,
      ...(barcode.unitId ? { unitId: barcode.unitId } : {}),
    },
  });
  return data ?? null;
}

export async function removeBarcode(skuId: string, code: string): Promise<void> {
  await api.DELETE("/api/v1/skus/{id}/barcodes/{code}", {
    params: { path: { id: skuId, code } },
  });
}

/** PNG or JPEG up to 5 MB, as the server takes it (CATL-08, ProductImageService). */
export const PRODUCT_IMAGE_TYPES = ["image/png", "image/jpeg"];
export const PRODUCT_IMAGE_MAX_BYTES = 5 * 1024 * 1024;

/** Shows a new image on the product; the server scales it down and raises the version. */
export async function uploadProductImage(productId: string, file: File) {
  const body = new FormData();
  body.append("file", file);
  // A FormData body goes as multipart/form-data, with the browser's own boundary.
  const { data } = await api.POST("/api/v1/products/{id}/image", {
    params: { path: { id: productId } },
    body: body as never,
  });
  return data;
}

export async function removeProductImage(productId: string): Promise<void> {
  await api.DELETE("/api/v1/products/{id}/image", { params: { path: { id: productId } } });
}
