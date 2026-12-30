// What the Categories & brands page reads and changes (CATL-01, A-22): the shop's two-level
// category tree, in the order of the register's category buttons, and its brands. Both are
// archived, never deleted, so products keep them; every change is from the version read (CORE-07).
import type { ApiComponents } from "@retailos/api-client";
import { useQuery } from "@tanstack/react-query";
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
