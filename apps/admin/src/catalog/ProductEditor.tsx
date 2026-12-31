// A-21 Product editor (CATL-03, ../Doc/ui-screens.html; prototype #products): a new product with
// its first SKU, or an existing one's details, SKUs and each SKU's packs (CATL-02). Someone with
// catalog.edit changes it; others who may read products see it read-only. The server checks both.
// Variants came with CATL-04, barcodes with CATL-05 and the image with CATL-08; prices come with
// the pricing tasks.
import { useTranslation } from "@retailos/i18n";
import {
  Button,
  Dialog,
  DialogClose,
  DialogContent,
  DialogFooter,
  DialogTrigger,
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
import { useEffect, useId, useState } from "react";
import { z } from "zod";
import { useSession } from "../session";
import { Card, Note, Problem, useProblem } from "../shell/page";
import {
  BARCODE_TYPES,
  addBarcode,
  addSku,
  archiveProduct,
  categoryLabel,
  createProduct,
  plainFactor,
  productKeys,
  removeBarcode,
  saveProduct,
  savePacks,
  saveSku,
  useBrands,
  useCategories,
  usePacks,
  useProduct,
  useTaxRates,
  useUnits,
  guessBarcodeType,
  type BarcodeType,
  type Packs,
  type Product,
  type ProductDetails,
  type Sku,
} from "./api";
import { ImageCard } from "./ProductImage";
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
      {/* Keyed by product, not version: a new image (CATL-08) raises the version without wiping
          what is being typed; a save resets the form itself. */}
      <DetailsCard key={product.data.id} product={product.data} />
      <ImageCard product={product.data} />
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
  soldByWeight: z.boolean(),
  barcode: z.string().trim().max(200),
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
    soldByWeight: false,
    barcode: "",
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
        form.reset({ ...values, ...details, brandId: saved.brandId ?? "" });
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
      soldByWeight: values.soldByWeight,
      barcode: values.barcode,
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
              <label className="flex items-start gap-3 text-sm">
                <input
                  type="checkbox"
                  className="mt-1 h-4 w-4"
                  {...form.register("soldByWeight")}
                />
                <span className="flex flex-col">
                  <b className="font-semibold text-fg">{t("admin.products.soldByWeight")}</b>
                  <span className="text-fg-muted">{t("admin.products.soldByWeightHint")}</span>
                </span>
              </label>
              <FormTextField
                name="barcode"
                label={t("admin.products.barcode")}
                hint={t("admin.products.barcodeHint")}
                placeholder="4791234567891"
                autoComplete="off"
                maxLength={64}
              />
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
  const mayEdit = useSession().can({ anyOf: ["catalog.edit"] });
  return (
    <Card
      title={t("admin.products.skus")}
      action={mayEdit && !product.archived && <SkuDialog productId={product.id ?? ""} />}
    >
      <ul className="flex flex-col gap-4">
        {(product.skus ?? []).map((sku) => (
          <SkuItem key={`${sku.id}-${sku.version}`} productId={product.id ?? ""} sku={sku} />
        ))}
      </ul>
      <Note>{t("admin.products.unitFixed")}</Note>
    </Card>
  );
}

function SkuItem({ productId, sku }: { productId: string; sku: Sku }) {
  const { t } = useTranslation();
  const toast = useToast();
  const queryClient = useQueryClient();
  const mayEdit = useSession().can({ anyOf: ["catalog.edit"] });
  const units = useUnits().data ?? [];
  const unit = units.find((u) => u.id === sku.baseUnitId);
  const [error, show, clear] = useProblem();

  async function setArchived(archived: boolean) {
    clear();
    try {
      await saveSku(sku, { archived });
      toast({
        title: t(archived ? "admin.catalog.archived" : "admin.catalog.restored", {
          name: sku.skuCode,
        }),
      });
    } catch (failure) {
      show(failure);
    } finally {
      await queryClient.invalidateQueries({ queryKey: productKeys.one(productId) });
    }
  }

  return (
    <li
      aria-label={sku.skuCode}
      className="flex flex-col gap-3 rounded-control border border-border p-4"
    >
      <div className="flex flex-wrap items-center justify-between gap-2">
        <span className="flex flex-wrap items-baseline gap-x-3 gap-y-1 text-sm">
          <b className="font-mono font-semibold text-fg">{sku.skuCode}</b>
          {sku.variantLabel && <span className="text-fg">{sku.variantLabel}</span>}
          <span className="text-fg-muted">
            {t("admin.products.keptIn", { unit: unit?.name ?? "" })}
          </span>
          {sku.soldByWeight && <Tag>{t("admin.products.weighed")}</Tag>}
          {sku.reorderLevel && (
            <Tag>
              {t("admin.products.reorderAt", {
                level: plainFactor(sku.reorderLevel),
                unit: unit?.symbol ?? "",
              })}
            </Tag>
          )}
          {sku.archived && <Tag>{t("admin.catalog.archivedTag")}</Tag>}
        </span>
        {mayEdit && (
          <span className="flex gap-1">
            {!sku.archived && <SkuDialog productId={productId} sku={sku} />}
            <Button variant="ghost" size="sm" onClick={() => void setArchived(!sku.archived)}>
              {t(sku.archived ? "admin.catalog.restore" : "admin.catalog.archive")}
            </Button>
          </span>
        )}
      </div>
      <Problem error={error} />
      <Barcodes productId={productId} sku={sku} />
      {!sku.archived && <PacksEditor sku={sku} />}
    </li>
  );
}

function Tag({ children }: { children: React.ReactNode }) {
  return (
    <span className="rounded-full bg-subtle px-2 py-0.5 text-xs font-medium text-fg-muted">
      {children}
    </span>
  );
}

/** Adds a variant to the product, or changes the one given; its unit is chosen once. */
function SkuDialog({ productId, sku }: { productId: string; sku?: Sku }) {
  const { t } = useTranslation();
  const toast = useToast();
  const queryClient = useQueryClient();
  const units = useUnits().data ?? [];
  const unitId = useId();
  const [open, setOpen] = useState(false);
  const defaults = {
    skuCode: sku?.skuCode ?? "",
    variantLabel: sku?.variantLabel ?? "",
    baseUnitId: sku?.baseUnitId ?? "",
    soldByWeight: sku?.soldByWeight ?? false,
    reorderLevel: plainFactor(sku?.reorderLevel),
    barcode: "",
  };
  const form = useZodForm(
    z.object({
      skuCode: z.string().trim().min(1).max(40),
      variantLabel: z.string().trim().max(60),
      baseUnitId: sku ? z.string() : z.string().min(1),
      soldByWeight: z.boolean(),
      reorderLevel: z
        .string()
        .trim()
        .refine((v) => v === "" || DECIMAL.test(v), t("admin.products.levelRule")),
      barcode: z.string().trim().max(200),
    }),
    { defaultValues: defaults },
  );
  const title = sku ? t("admin.products.changeSku") : t("admin.products.addSku");

  async function submit(values: typeof defaults) {
    const details = {
      skuCode: values.skuCode,
      variantLabel: values.variantLabel,
      soldByWeight: values.soldByWeight,
      reorderLevel: values.reorderLevel,
    };
    const saved = sku
      ? await saveSku(sku, details)
      : await addSku(productId, values.baseUnitId, details, values.barcode);
    await queryClient.invalidateQueries({ queryKey: productKeys.one(productId) });
    await queryClient.invalidateQueries({ queryKey: productKeys.all });
    setOpen(false);
    form.reset(defaults);
    if (saved) {
      toast({
        title: t(sku ? "admin.products.saved" : "admin.products.added", { name: saved.skuCode }),
      });
    }
  }

  return (
    <Dialog
      open={open}
      onOpenChange={(next) => {
        setOpen(next);
        if (!next) form.reset(defaults);
      }}
    >
      <DialogTrigger asChild>
        {sku ? (
          <Button
            variant="ghost"
            size="sm"
            aria-label={t("admin.products.changeNamed", { sku: sku.skuCode })}
            onClick={() => setOpen(true)}
          >
            {t("admin.units.changeShort")}
          </Button>
        ) : (
          <Button variant="secondary" size="sm" onClick={() => setOpen(true)}>
            <Plus size={16} aria-hidden />
            {title}
          </Button>
        )}
      </DialogTrigger>
      <DialogContent title={title}>
        <Form form={form} onSubmit={submit}>
          <div className="grid gap-4 sm:grid-cols-2">
            <FormTextField
              name="skuCode"
              label={t("admin.products.skuCode")}
              placeholder="PAN-1000"
              maxLength={40}
              autoFocus
            />
            <FormTextField
              name="variantLabel"
              label={t("admin.products.variant")}
              hint={t("admin.products.optional")}
              placeholder="1000 mg"
              maxLength={60}
            />
          </div>
          <Select
            id={unitId}
            label={t("admin.products.baseUnit")}
            hint={t(sku ? "admin.products.unitFixed" : "admin.products.baseUnitHint")}
          >
            <select
              id={unitId}
              className={selectClass}
              disabled={Boolean(sku)}
              defaultValue={defaults.baseUnitId}
              {...(sku ? {} : form.register("baseUnitId"))}
            >
              <option value="" disabled>
                {t("admin.products.choose")}
              </option>
              {units
                .filter((u) => !u.archived || u.id === sku?.baseUnitId)
                .map((u) => (
                  <option key={u.id} value={u.id}>
                    {u.name}
                  </option>
                ))}
            </select>
          </Select>
          <label className="flex items-start gap-3 text-sm">
            <input
              type="checkbox"
              className="mt-1 h-4 w-4"
              defaultChecked={defaults.soldByWeight}
              {...form.register("soldByWeight")}
            />
            <span className="flex flex-col">
              <b className="font-semibold text-fg">{t("admin.products.soldByWeight")}</b>
              <span className="text-fg-muted">{t("admin.products.soldByWeightHint")}</span>
            </span>
          </label>
          <FormTextField
            name="reorderLevel"
            label={t("admin.products.reorderLevel")}
            hint={t("admin.products.reorderLevelHint")}
            inputMode="decimal"
            maxLength={16}
          />
          {!sku && (
            <FormTextField
              name="barcode"
              label={t("admin.products.barcode")}
              hint={t("admin.products.barcodeHint")}
              autoComplete="off"
              maxLength={64}
            />
          )}
          <FormError />
          <DialogFooter>
            <DialogClose asChild>
              <Button variant="secondary">{t("admin.branches.cancel")}</Button>
            </DialogClose>
            <FormSubmit>{sku ? t("admin.catalog.save") : title}</FormSubmit>
          </DialogFooter>
        </Form>
      </DialogContent>
    </Dialog>
  );
}

// ---- Barcodes (CATL-05) ----------------------------------------------------------------------------

/** An SKU's barcodes, each removable, and a dialog to add one. */
function Barcodes({ productId, sku }: { productId: string; sku: Sku }) {
  const { t } = useTranslation();
  const toast = useToast();
  const queryClient = useQueryClient();
  const mayEdit = useSession().can({ anyOf: ["catalog.edit"] }) && !sku.archived;
  const units = useUnits().data ?? [];
  const [error, show, clear] = useProblem();
  const codes = sku.barcodes ?? [];

  async function remove(code: string) {
    clear();
    try {
      await removeBarcode(sku.id ?? "", code);
      toast({ title: t("admin.products.barcodeRemoved", { code }) });
    } catch (failure) {
      show(failure);
    } finally {
      await queryClient.invalidateQueries({ queryKey: productKeys.one(productId) });
    }
  }

  return (
    <div className="flex flex-col gap-2 border-t border-divider pt-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="text-sm font-semibold text-fg">{t("admin.products.barcodes")}</h3>
        {mayEdit && <BarcodeDialog productId={productId} sku={sku} />}
      </div>
      {codes.length === 0 ? (
        <Note>{t("admin.products.noBarcodes")}</Note>
      ) : (
        <ul aria-label={t("admin.products.barcodes")} className="flex flex-wrap gap-2 text-sm">
          {codes.map((b) => {
            const pack = units.find((u) => u.id === b.unitId);
            return (
              <li
                key={b.code}
                className="flex items-center gap-2 rounded-control border border-border py-1 pl-3 pr-1"
              >
                <span className="font-mono text-fg">{b.code}</span>
                <Tag>{t(`admin.products.type_${b.type ?? "INTERNAL"}`)}</Tag>
                {pack && <Tag>{t("admin.products.packTag", { unit: pack.name })}</Tag>}
                {mayEdit && (
                  <Button
                    variant="ghost"
                    size="sm"
                    aria-label={t("admin.products.removeBarcode", { code: b.code })}
                    onClick={() => void remove(b.code ?? "")}
                  >
                    <X size={16} aria-hidden />
                  </Button>
                )}
              </li>
            );
          })}
        </ul>
      )}
      <Problem error={error} />
    </div>
  );
}

/** Adds a barcode, scanned or typed, on the SKU's base unit or one of its packs. */
function BarcodeDialog({ productId, sku }: { productId: string; sku: Sku }) {
  const { t } = useTranslation();
  const toast = useToast();
  const queryClient = useQueryClient();
  const units = useUnits().data ?? [];
  const packs = usePacks(sku.id ?? "").data?.packs ?? [];
  const ids = { type: useId(), pack: useId() };
  const [open, setOpen] = useState(false);
  const base = units.find((u) => u.id === sku.baseUnitId);
  const defaults = { code: "", type: "EAN13" as BarcodeType, unitId: "" };
  const form = useZodForm(
    z.object({
      code: z.string().trim().min(1).max(200),
      type: z.enum(["EAN13", "GS1_DM", "PLU", "INTERNAL"]),
      unitId: z.string(),
    }),
    { defaultValues: defaults },
  );
  const code = form.watch("code");
  // Until the person picks a type, it follows the code (a scanner types it in one go).
  useEffect(() => {
    if (!form.getFieldState("type").isDirty) form.setValue("type", guessBarcodeType(code));
  }, [code, form]);

  async function submit(values: typeof defaults) {
    const made = await addBarcode(sku.id ?? "", values);
    await queryClient.invalidateQueries({ queryKey: productKeys.one(productId) });
    await queryClient.invalidateQueries({ queryKey: productKeys.all });
    setOpen(false);
    form.reset(defaults);
    if (made) toast({ title: t("admin.products.barcodeAdded", { code: made.code }) });
  }

  return (
    <Dialog
      open={open}
      onOpenChange={(next) => {
        setOpen(next);
        if (!next) form.reset(defaults);
      }}
    >
      <DialogTrigger asChild>
        <Button
          variant="ghost"
          size="sm"
          aria-label={`${t("admin.products.addBarcode")} · ${sku.skuCode}`}
          onClick={() => setOpen(true)}
        >
          <Plus size={16} aria-hidden />
          {t("admin.products.addBarcode")}
        </Button>
      </DialogTrigger>
      <DialogContent title={`${t("admin.products.addBarcode")} · ${sku.skuCode}`}>
        <Form form={form} onSubmit={submit}>
          <FormTextField
            name="code"
            label={t("admin.products.barcode")}
            placeholder="4791234567891"
            autoComplete="off"
            maxLength={64}
            autoFocus
          />
          <div className="grid gap-4 sm:grid-cols-2">
            <Select
              id={ids.type}
              label={t("admin.products.barcodeType")}
              hint={t("admin.products.typeHint")}
            >
              <select
                id={ids.type}
                className={selectClass}
                defaultValue={defaults.type}
                {...form.register("type")}
              >
                {BARCODE_TYPES.map((type) => (
                  <option key={type} value={type}>
                    {t(`admin.products.type_${type}`)}
                  </option>
                ))}
              </select>
            </Select>
            <Select id={ids.pack} label={t("admin.products.onPack")}>
              <select
                id={ids.pack}
                className={selectClass}
                defaultValue={defaults.unitId}
                {...form.register("unitId")}
              >
                <option value="">
                  {t("admin.products.baseUnitPack", { unit: base?.name ?? "" })}
                </option>
                {packs.map((p) => (
                  <option key={p.unitId} value={p.unitId}>
                    {`1 ${units.find((u) => u.id === p.unitId)?.name ?? ""} = ${plainFactor(p.factor)} ${base?.name ?? ""}`}
                  </option>
                ))}
              </select>
            </Select>
          </div>
          <FormError />
          <DialogFooter>
            <DialogClose asChild>
              <Button variant="secondary">{t("admin.branches.cancel")}</Button>
            </DialogClose>
            <FormSubmit>{t("admin.products.addBarcode")}</FormSubmit>
          </DialogFooter>
        </Form>
      </DialogContent>
    </Dialog>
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
