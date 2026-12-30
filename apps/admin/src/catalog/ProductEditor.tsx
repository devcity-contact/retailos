// A-21 Product editor (CATL-03, ../Doc/ui-screens.html; prototype #products): a new product with
// its first SKU, or an existing one's details, SKUs and each SKU's packs (CATL-02). Someone with
// catalog.edit changes it; others who may read products see it read-only. The server checks both.
// More SKUs, barcodes and prices come with CATL-04, CATL-05 and the pricing tasks.
import { useTranslation } from "@retailos/i18n";
import {
  Button,
  Form,
  FormError,
  FormSubmit,
  FormTextField,
  TextField,
  useToast,
  useZodForm,
} from "@retailos/ui";
import { useQueryClient } from "@tanstack/react-query";
import { Link, useNavigate } from "@tanstack/react-router";
import { ArrowLeft, Plus, X } from "lucide-react";
import { useId, useState } from "react";
import { z } from "zod";
import { useSession } from "../session";
import { Card, Note, Problem, useProblem } from "../shell/page";
import {
  archiveProduct,
  categoryLabel,
  createProduct,
  plainFactor,
  productKeys,
  saveProduct,
  savePacks,
  useBrands,
  useCategories,
  usePacks,
  useProduct,
  useTaxRates,
  useUnits,
  type Packs,
  type Product,
  type ProductDetails,
  type Sku,
} from "./api";
import { Select } from "./ProductsPage";

const selectClass =
  "h-12 rounded-control border border-border bg-surface px-3 text-[15px] text-fg disabled:opacity-60";

function BackLink() {
  const { t } = useTranslation();
  return (
    <Link
      to="/products"
      className="flex h-10 w-fit items-center gap-1.5 rounded-control px-3 text-sm font-semibold text-primary hover:bg-hover"
    >
      <ArrowLeft size={16} aria-hidden />
      {t("admin.products.title")}
    </Link>
  );
}

/** A-21 for a new product: its details and its first SKU. */
export function NewProductPage() {
  return (
    <div className="flex flex-col gap-4">
      <BackLink />
      <DetailsCard />
    </div>
  );
}

/** A-21 for an existing product. */
export function ProductPage({ productId }: { productId: string }) {
  const { t } = useTranslation();
  const product = useProduct(productId);
  if (!product.data) {
    return (
      <p className="text-sm text-fg-muted">
        {t(product.isError ? "form.unexpected" : "admin.signIn.loading")}
      </p>
    );
  }
  return (
    <div className="flex flex-col gap-4">
      <BackLink />
      <DetailsCard key={product.data.version} product={product.data} />
      <SkusCard product={product.data} />
    </div>
  );
}

const detailsSchema = z.object({
  name: z.string().trim().min(1).max(120),
  nameSi: z.string().trim().max(120),
  nameTa: z.string().trim().max(120),
  categoryId: z.string().min(1),
  brandId: z.string(),
  taxRateId: z.string().min(1),
  batchTracked: z.boolean(),
  skuCode: z.string().trim().max(40),
  variantLabel: z.string().trim().max(60),
  baseUnitId: z.string(),
});

type DetailsValues = z.infer<typeof detailsSchema>;

/** The form waits for its choices: a select set up before its options would lose its value. */
function DetailsCard({ product }: { product?: Product }) {
  const { t } = useTranslation();
  const lists = [useCategories(), useBrands(), useTaxRates(), useUnits()];
  if (lists.some((list) => !list.data)) {
    return (
      <p className="text-sm text-fg-muted">
        {t(lists.some((list) => list.isError) ? "form.unexpected" : "admin.signIn.loading")}
      </p>
    );
  }
  return <DetailsForm {...(product ? { product } : {})} />;
}

function DetailsForm({ product }: { product?: Product }) {
  const { t } = useTranslation();
  const toast = useToast();
  const queryClient = useQueryClient();
  const navigate = useNavigate();
  const mayEdit = useSession().can({ anyOf: ["catalog.edit"] });
  const categories = useCategories().data ?? [];
  const brands = useBrands().data ?? [];
  const rates = useTaxRates().data ?? [];
  const units = useUnits().data ?? [];
  const ids = { category: useId(), brand: useId(), tax: useId(), unit: useId() };
  const isNew = !product;
  const defaults: DetailsValues = {
    name: product?.name ?? "",
    nameSi: product?.nameSi ?? "",
    nameTa: product?.nameTa ?? "",
    categoryId: product?.categoryId ?? "",
    brandId: product?.brandId ?? "",
    taxRateId: product?.taxRateId ?? "",
    batchTracked: product?.batchTracked ?? false,
    skuCode: "",
    variantLabel: "",
    baseUnitId: "",
  };
  const form = useZodForm(
    isNew
      ? detailsSchema.extend({
          skuCode: z.string().trim().min(1).max(40),
          baseUnitId: z.string().min(1),
        })
      : detailsSchema,
    { defaultValues: defaults },
  );
  const [error, show, clear] = useProblem();

  async function submit(values: DetailsValues) {
    const details: ProductDetails = {
      name: values.name,
      nameSi: values.nameSi,
      nameTa: values.nameTa,
      categoryId: values.categoryId,
      brandId: values.brandId,
      taxRateId: values.taxRateId,
      batchTracked: values.batchTracked,
    };
    if (product) {
      const saved = await saveProduct(product, details);
      if (saved) {
        queryClient.setQueryData(productKeys.one(saved.id ?? ""), saved);
        await queryClient.invalidateQueries({ queryKey: productKeys.all });
        toast({ title: t("admin.products.saved", { name: saved.name }) });
      }
      return;
    }
    const made = await createProduct(details, {
      skuCode: values.skuCode,
      variantLabel: values.variantLabel,
      baseUnitId: values.baseUnitId,
    });
    await queryClient.invalidateQueries({ queryKey: productKeys.all });
    if (made) {
      toast({ title: t("admin.products.added", { name: made.name }) });
      await navigate({ to: "/products/$productId", params: { productId: made.id ?? "" } });
    }
  }

  async function setArchived(archived: boolean) {
    if (!product) return;
    clear();
    try {
      const saved = await archiveProduct(product, archived);
      if (saved) queryClient.setQueryData(productKeys.one(saved.id ?? ""), saved);
      await queryClient.invalidateQueries({ queryKey: productKeys.all });
      toast({
        title: t(archived ? "admin.catalog.archived" : "admin.catalog.restored", {
          name: product.name,
        }),
      });
    } catch (failure) {
      show(failure);
    }
  }

  // A category, brand or tax rate the product already has stays offered even if archived since.
  const categoryOptions = categories.filter((c) => !c.archived || c.id === product?.categoryId);
  const brandOptions = brands.filter((b) => !b.archived || b.id === product?.brandId);
  const title = product
    ? `${product.name}${product.archived ? ` · ${t("admin.catalog.archivedTag")}` : ""}`
    : t("admin.products.new");

  return (
    <Card title={title}>
      <Form form={form} onSubmit={submit}>
        <fieldset disabled={!mayEdit} className="flex flex-col gap-4">
          <FormTextField
            name="name"
            label={t("admin.products.name")}
            placeholder="Panadol 500mg"
            maxLength={120}
            autoFocus={isNew}
          />
          <div className="grid gap-4 sm:grid-cols-2">
            <FormTextField
              name="nameSi"
              label={t("admin.products.nameSi")}
              hint={t("admin.products.optional")}
              lang="si"
              maxLength={120}
            />
            <FormTextField
              name="nameTa"
              label={t("admin.products.nameTa")}
              hint={t("admin.products.optional")}
              lang="ta"
              maxLength={120}
            />
          </div>
          <div className="grid gap-4 sm:grid-cols-3">
            <Select id={ids.category} label={t("admin.products.category")}>
              <select
                id={ids.category}
                className={selectClass}
                defaultValue={defaults.categoryId}
                {...form.register("categoryId")}
              >
                <option value="" disabled>
                  {t("admin.products.choose")}
                </option>
                {categoryOptions.map((c) => (
                  <option key={c.id} value={c.id}>
                    {categoryLabel(categories, c.id)}
                  </option>
                ))}
              </select>
            </Select>
            <Select id={ids.brand} label={t("admin.products.brand")}>
              <select
                id={ids.brand}
                className={selectClass}
                defaultValue={defaults.brandId}
                {...form.register("brandId")}
              >
                <option value="">{t("admin.products.noBrand")}</option>
                {brandOptions.map((b) => (
                  <option key={b.id} value={b.id}>
                    {b.name}
                  </option>
                ))}
              </select>
            </Select>
            <Select id={ids.tax} label={t("admin.products.taxRate")}>
              <select
                id={ids.tax}
                className={selectClass}
                defaultValue={defaults.taxRateId}
                {...form.register("taxRateId")}
              >
                <option value="" disabled>
                  {t("admin.products.choose")}
                </option>
                {rates.map((r) => (
                  <option key={r.id} value={r.id}>
                    {r.name}
                  </option>
                ))}
              </select>
            </Select>
          </div>
          <label className="flex items-start gap-3 text-sm">
            <input
              type="checkbox"
              className="mt-1 h-4 w-4"
              defaultChecked={defaults.batchTracked}
              {...form.register("batchTracked")}
            />
            <span className="flex flex-col">
              <b className="font-semibold text-fg">{t("admin.products.batchTracked")}</b>
              <span className="text-fg-muted">{t("admin.products.batchTrackedHint")}</span>
            </span>
          </label>
          {isNew && (
            <div className="flex flex-col gap-4 border-t border-divider pt-4">
              <h3 className="text-sm font-semibold text-fg">{t("admin.products.firstSku")}</h3>
              <div className="grid gap-4 sm:grid-cols-3">
                <FormTextField
                  name="skuCode"
                  label={t("admin.products.skuCode")}
                  placeholder="PAN-500"
                  maxLength={40}
                />
                <FormTextField
                  name="variantLabel"
                  label={t("admin.products.variant")}
                  hint={t("admin.products.optional")}
                  placeholder="500 mg"
                  maxLength={60}
                />
                <Select
                  id={ids.unit}
                  label={t("admin.products.baseUnit")}
                  hint={t("admin.products.baseUnitHint")}
                >
                  <select
                    id={ids.unit}
                    className={selectClass}
                    defaultValue=""
                    {...form.register("baseUnitId")}
                  >
                    <option value="" disabled>
                      {t("admin.products.choose")}
                    </option>
                    {units
                      .filter((u) => !u.archived)
                      .map((u) => (
                        <option key={u.id} value={u.id}>
                          {u.name}
                        </option>
                      ))}
                  </select>
                </Select>
              </div>
            </div>
          )}
        </fieldset>
        <FormError />
        {mayEdit && (
          <div className="flex flex-wrap justify-between gap-2">
            {product ? (
              <Button
                variant={product.archived ? "secondary" : "danger-outline"}
                onClick={() => void setArchived(!product.archived)}
              >
                {t(product.archived ? "admin.catalog.restore" : "admin.catalog.archive")}
              </Button>
            ) : (
              <span />
            )}
            <span className="flex gap-2">
              {product && (
                <Button
                  variant="secondary"
                  disabled={!form.formState.isDirty}
                  onClick={() => form.reset()}
                >
                  {t("admin.business.discard")}
                </Button>
              )}
              <FormSubmit disabled={Boolean(product) && !form.formState.isDirty}>
                {t(product ? "admin.catalog.save" : "admin.products.create")}
              </FormSubmit>
            </span>
          </div>
        )}
      </Form>
      <Problem error={error} />
      {product?.archived && <Note>{t("admin.products.archivedNote")}</Note>}
      {!mayEdit && <Note>{t("admin.products.editorsChange")}</Note>}
    </Card>
  );
}

// ---- SKUs and their packs --------------------------------------------------------------------------

function SkusCard({ product }: { product: Product }) {
  const { t } = useTranslation();
  const units = useUnits().data ?? [];
  return (
    <Card title={t("admin.products.skus")}>
      <ul className="flex flex-col gap-4">
        {(product.skus ?? []).map((sku) => (
          <li key={sku.id} className="flex flex-col gap-3 rounded-control border border-border p-4">
            <span className="flex flex-wrap items-baseline gap-x-3 text-sm">
              <b className="font-mono font-semibold text-fg">{sku.skuCode}</b>
              {sku.variantLabel && <span className="text-fg">{sku.variantLabel}</span>}
              <span className="text-fg-muted">
                {t("admin.products.keptIn", {
                  unit: units.find((u) => u.id === sku.baseUnitId)?.name ?? "",
                })}
              </span>
            </span>
            <PacksEditor sku={sku} />
          </li>
        ))}
      </ul>
      <Note>{t("admin.products.moreSkusLater")}</Note>
    </Card>
  );
}

interface PackRow {
  key: number;
  unitId: string;
  factor: string;
}

/** A decimal string, as quantities travel (INV-03): digits, and up to 3 after the point. */
const DECIMAL = /^\d{1,11}(\.\d{1,3})?$/;

function PacksEditor({ sku }: { sku: Sku }) {
  const packs = usePacks(sku.id ?? "");
  if (!packs.data) return null;
  return <PacksForm key={packs.data.version} sku={sku} packs={packs.data} />;
}

function PacksForm({ sku, packs }: { sku: Sku; packs: Packs }) {
  const { t } = useTranslation();
  const toast = useToast();
  const queryClient = useQueryClient();
  const mayEdit = useSession().can({ anyOf: ["catalog.edit"] });
  const units = useUnits().data ?? [];
  const base = units.find((u) => u.id === sku.baseUnitId);
  const initial: PackRow[] = (packs.packs ?? []).map((p, key) => ({
    key,
    unitId: p.unitId ?? "",
    factor: plainFactor(p.factor),
  }));
  const [rows, setRows] = useState<PackRow[]>(initial);
  const [next, setNext] = useState(initial.length);
  const [saving, setSaving] = useState(false);
  const [error, show, clear] = useProblem();
  const dirty =
    JSON.stringify(rows.map(({ unitId, factor }) => [unitId, factor])) !==
    JSON.stringify(initial.map(({ unitId, factor }) => [unitId, factor]));
  const valid = rows.every((r) => r.unitId && DECIMAL.test(r.factor) && Number(r.factor) > 0);
  const choices = units.filter((u) => !u.archived && u.id !== sku.baseUnitId);

  async function save() {
    clear();
    setSaving(true);
    try {
      await savePacks(
        packs,
        rows.map((r) => ({ unitId: r.unitId, factor: r.factor })),
      );
      toast({ title: t("admin.products.packsSaved", { sku: sku.skuCode }) });
    } catch (failure) {
      show(failure);
    } finally {
      await queryClient.invalidateQueries({ queryKey: productKeys.packs(sku.id ?? "") });
      setSaving(false);
    }
  }

  const change = (key: number, value: Partial<PackRow>) =>
    setRows((list) => list.map((r) => (r.key === key ? { ...r, ...value } : r)));

  return (
    <div className="flex flex-col gap-2 border-t border-divider pt-3">
      <h3 className="text-sm font-semibold text-fg">{t("admin.units.packsTitle")}</h3>
      {rows.length === 0 && <Note>{t("admin.products.noPacks")}</Note>}
      <ul
        aria-label={t("admin.products.packsOf", { sku: sku.skuCode })}
        className="flex flex-col gap-2"
      >
        {rows.map((row) => (
          <li key={row.key} className="flex flex-wrap items-end gap-2 text-sm">
            <span className="pb-3 text-fg">1</span>
            <select
              aria-label={t("admin.products.packUnit")}
              className={selectClass}
              disabled={!mayEdit}
              value={row.unitId}
              onChange={(event) => change(row.key, { unitId: event.target.value })}
            >
              <option value="" disabled>
                {t("admin.products.choose")}
              </option>
              {units
                .filter((u) => choices.includes(u) || u.id === row.unitId)
                .map((u) => (
                  <option key={u.id} value={u.id}>
                    {u.name}
                  </option>
                ))}
            </select>
            <span className="pb-3 text-fg">=</span>
            <span className="w-28">
              <TextField
                label={t("admin.products.packHolds")}
                inputMode="decimal"
                disabled={!mayEdit}
                value={row.factor}
                onChange={(event) => change(row.key, { factor: event.target.value.trim() })}
              />
            </span>
            <span className="pb-3 text-fg-muted">{base?.name ?? ""}</span>
            {mayEdit && (
              <Button
                variant="ghost"
                size="sm"
                aria-label={t("admin.products.removePack")}
                onClick={() => setRows((list) => list.filter((r) => r.key !== row.key))}
              >
                <X size={16} aria-hidden />
              </Button>
            )}
          </li>
        ))}
      </ul>
      {mayEdit && (
        <div className="flex flex-wrap justify-between gap-2">
          <Button
            variant="ghost"
            size="sm"
            disabled={choices.length === 0}
            onClick={() => {
              setRows((list) => [...list, { key: next, unitId: "", factor: "" }]);
              setNext((n) => n + 1);
            }}
          >
            <Plus size={16} aria-hidden />
            {t("admin.products.addPack")}
          </Button>
          <Button
            variant="primary"
            size="sm"
            disabled={!dirty || !valid || saving}
            onClick={() => void save()}
          >
            {t("admin.products.savePacks")}
          </Button>
        </div>
      )}
      <Problem error={error} />
      <Note>{t("admin.products.packsHint", { unit: base?.name ?? "" })}</Note>
    </div>
  );
}
