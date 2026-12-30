// A-20 Products (CATL-03, ../Doc/ui-screens.html; prototype #products): the shop's products,
// found by name in any language, SKU code or barcode, and narrowed by category, brand and status.
// Anyone who edits the catalog or prices, or receives stock, reads it; adding needs catalog.edit.
import { useTranslation } from "@retailos/i18n";
import { Button, cx, TextField } from "@retailos/ui";
import { Link } from "@tanstack/react-router";
import { FolderTree, Plus, Ruler } from "lucide-react";
import { useId, useState } from "react";
import { useSession } from "../session";
import { CATALOG_PAGE } from "../shell/nav";
import { Card, Note } from "../shell/page";
import {
  categoryLabel,
  useBrands,
  useCategories,
  useProducts,
  useTaxRates,
  type ProductFilter,
  type ProductSummary,
} from "./api";

export function ProductsPage() {
  const { t } = useTranslation();
  const session = useSession();
  const mayEdit = session.can({ anyOf: ["catalog.edit"] });
  const [filter, setFilter] = useState<ProductFilter>({
    q: "",
    categoryId: "",
    brandId: "",
    status: "ACTIVE",
  });
  const set = (change: Partial<ProductFilter>) => setFilter((f) => ({ ...f, ...change }));
  const products = useProducts(filter);
  const items = products.data?.pages.flatMap((page) => page.items ?? []) ?? [];
  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center justify-end gap-2">
        {session.can(CATALOG_PAGE) && (
          <SubLink to="/products/categories" icon={<FolderTree size={16} aria-hidden />}>
            {t("admin.catalog.title")}
          </SubLink>
        )}
        <SubLink to="/products/units" icon={<Ruler size={16} aria-hidden />}>
          {t("admin.units.title")}
        </SubLink>
        {mayEdit && (
          <Link
            to="/products/new"
            className="flex h-10 items-center gap-1.5 rounded-control bg-primary px-3.5 text-sm font-semibold text-on-primary hover:bg-primary-hover"
          >
            <Plus size={16} aria-hidden />
            {t("admin.products.add")}
          </Link>
        )}
      </div>
      <Card title={t("admin.products.title")}>
        <Filters filter={filter} set={set} />
        {!products.data ? (
          <p className="text-sm text-fg-muted">
            {t(products.isError ? "form.unexpected" : "admin.signIn.loading")}
          </p>
        ) : items.length === 0 ? (
          <Note>
            {t(
              filter.q || filter.categoryId || filter.brandId
                ? "admin.products.noneFound"
                : filter.status === "ARCHIVED"
                  ? "admin.products.noneArchived"
                  : "admin.products.none",
            )}
          </Note>
        ) : (
          <ProductTable items={items} />
        )}
        {products.hasNextPage && (
          <Button
            variant="secondary"
            className="self-center"
            disabled={products.isFetchingNextPage}
            onClick={() => void products.fetchNextPage()}
          >
            {t("admin.staff.more")}
          </Button>
        )}
      </Card>
    </div>
  );
}

function SubLink({
  to,
  icon,
  children,
}: {
  to: "/products/categories" | "/products/units";
  icon: React.ReactNode;
  children: React.ReactNode;
}) {
  return (
    <Link
      to={to}
      className="flex h-10 items-center gap-1.5 rounded-control px-3 text-sm font-semibold text-primary hover:bg-hover"
    >
      {icon}
      {children}
    </Link>
  );
}

const selectClass = "h-12 rounded-control border border-border bg-surface px-3 text-[15px] text-fg";

function Filters({
  filter,
  set,
}: {
  filter: ProductFilter;
  set: (change: Partial<ProductFilter>) => void;
}) {
  const { t } = useTranslation();
  const categories = useCategories();
  const brands = useBrands();
  const ids = { category: useId(), brand: useId(), status: useId() };
  const allCategories = categories.data ?? [];
  return (
    <div className="grid gap-3 md:grid-cols-[minmax(0,2fr)_repeat(3,minmax(0,1fr))] md:items-end">
      <TextField
        label={t("admin.products.search")}
        type="search"
        value={filter.q}
        placeholder={t("admin.products.searchHint")}
        onChange={(event) => set({ q: event.target.value })}
      />
      <Select id={ids.category} label={t("admin.products.category")}>
        <select
          id={ids.category}
          className={selectClass}
          value={filter.categoryId}
          onChange={(event) => set({ categoryId: event.target.value })}
        >
          <option value="">{t("admin.products.allCategories")}</option>
          {allCategories
            .filter((c) => !c.archived)
            .map((c) => (
              <option key={c.id} value={c.id}>
                {categoryLabel(allCategories, c.id)}
              </option>
            ))}
        </select>
      </Select>
      <Select id={ids.brand} label={t("admin.products.brand")}>
        <select
          id={ids.brand}
          className={selectClass}
          value={filter.brandId}
          onChange={(event) => set({ brandId: event.target.value })}
        >
          <option value="">{t("admin.products.allBrands")}</option>
          {(brands.data ?? [])
            .filter((b) => !b.archived)
            .map((b) => (
              <option key={b.id} value={b.id}>
                {b.name}
              </option>
            ))}
        </select>
      </Select>
      <Select id={ids.status} label={t("admin.products.status")}>
        <select
          id={ids.status}
          className={selectClass}
          value={filter.status}
          onChange={(event) => set({ status: event.target.value as ProductFilter["status"] })}
        >
          <option value="ACTIVE">{t("admin.products.active")}</option>
          <option value="ARCHIVED">{t("admin.catalog.archivedTitle")}</option>
        </select>
      </Select>
    </div>
  );
}

export function Select({
  id,
  label,
  hint,
  children,
}: {
  id: string;
  label: string;
  hint?: string;
  children: React.ReactNode;
}) {
  return (
    <div className="flex flex-col gap-1.5">
      <label htmlFor={id} className="text-[13px] font-medium text-fg-muted">
        {label}
      </label>
      {children}
      {hint && <span className="text-xs text-fg-muted">{hint}</span>}
    </div>
  );
}

function ProductTable({ items }: { items: ProductSummary[] }) {
  const { t } = useTranslation();
  const categories = useCategories().data ?? [];
  const brands = useBrands().data ?? [];
  const rates = useTaxRates().data ?? [];
  return (
    <ul aria-label={t("admin.products.title")} className="flex flex-col divide-y divide-divider">
      {items.map((product) => (
        <li key={product.id} className="grid gap-1 py-3 text-sm md:grid-cols-[2fr_1fr_1fr_1fr]">
          <span className="flex min-w-0 flex-col">
            <Link
              to="/products/$productId"
              params={{ productId: product.id ?? "" }}
              className="truncate font-semibold text-primary hover:underline"
            >
              {product.name}
            </Link>
            <span className="truncate text-fg-muted">
              {(product.skus ?? [])
                .map((sku) => [sku.skuCode, sku.variantLabel].filter(Boolean).join(" · "))
                .join(", ")}
            </span>
          </span>
          <span className="text-fg">{categoryLabel(categories, product.categoryId)}</span>
          <span className={cx(product.brandId ? "text-fg" : "text-fg-muted")}>
            {brands.find((b) => b.id === product.brandId)?.name ?? "—"}
          </span>
          <span className="flex flex-wrap items-center gap-2 text-fg-muted">
            {rates.find((r) => r.id === product.taxRateId)?.name ?? ""}
            {product.batchTracked && (
              <span className="rounded-full bg-subtle px-2 py-0.5 text-xs font-medium">
                {t("admin.products.batches")}
              </span>
            )}
          </span>
        </li>
      ))}
    </ul>
  );
}
