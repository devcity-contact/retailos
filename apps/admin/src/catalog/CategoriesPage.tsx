// A-22 Categories & brands (CATL-01, ../Doc/ui-screens.html; prototype #categories): the shop's
// category tree, whose order and colours are the register's category buttons, and its brands.
// Someone with catalog.edit changes them; price.edit alone reads them. The server checks both.
// Nothing is deleted: a category or brand is archived, and its products keep it.
import { useTranslation } from "@retailos/i18n";
import {
  Button,
  cx,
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
import { Link } from "@tanstack/react-router";
import { ArrowDown, ArrowLeft, ArrowUp, Plus, Ruler } from "lucide-react";
import { useId, useState } from "react";
import { z } from "zod";
import { useSession } from "../session";
import { Card, Note, Problem, useProblem } from "../shell/page";
import {
  addBrand,
  addCategory,
  catalogKeys,
  COLOURS,
  moved,
  orderCategories,
  saveBrand,
  saveCategory,
  useBrands,
  useCategories,
  type Brand,
  type Category,
} from "./api";

type Tab = "categories" | "brands";

export function CategoriesPage() {
  const { t } = useTranslation();
  const [tab, setTab] = useState<Tab>("categories");
  const tabs: Tab[] = ["categories", "brands"];
  return (
    <div className="flex flex-col gap-4">
      <Link
        to="/products"
        className="flex h-10 w-fit items-center gap-1.5 rounded-control px-3 text-sm font-semibold text-primary hover:bg-hover"
      >
        <ArrowLeft size={16} aria-hidden />
        {t("admin.products.title")}
      </Link>
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div role="tablist" aria-label={t("admin.catalog.title")} className="flex gap-2">
          {tabs.map((key) => (
            <button
              key={key}
              type="button"
              role="tab"
              id={`tab-${key}`}
              aria-selected={tab === key}
              aria-controls={`panel-${key}`}
              onClick={() => setTab(key)}
              className={cx(
                "h-10 rounded-control px-4 text-sm font-semibold",
                tab === key ? "bg-primary-tint text-primary" : "text-fg-muted hover:bg-hover",
              )}
            >
              {t(`admin.catalog.tabs.${key}`)}
            </button>
          ))}
        </div>
        <Link
          to="/products/units"
          className="flex h-10 items-center gap-1.5 rounded-control px-3 text-sm font-semibold text-primary hover:bg-hover"
        >
          <Ruler size={16} aria-hidden />
          {t("admin.units.title")}
        </Link>
      </div>
      <div role="tabpanel" id={`panel-${tab}`} aria-labelledby={`tab-${tab}`}>
        {tab === "categories" ? <CategoriesTab /> : <BrandsTab />}
      </div>
    </div>
  );
}

const useMayEdit = () => useSession().can({ anyOf: ["catalog.edit"] });

/** A category's colour dot; a dashed ring for the register's default. */
function Swatch({ colour, size = 14 }: { colour: string | undefined; size?: number }) {
  return (
    <span
      aria-hidden
      className={cx(
        "inline-block flex-none rounded-full",
        !colour && "border border-dashed border-border",
      )}
      style={{ width: size, height: size, ...(colour ? { background: colour } : {}) }}
    />
  );
}

// ---- Categories ------------------------------------------------------------------------------------

function CategoriesTab() {
  const { t } = useTranslation();
  const categories = useCategories();
  const [chosen, setChosen] = useState<string | undefined>();
  if (!categories.data) {
    return (
      <p className="text-sm text-fg-muted">
        {t(categories.isError ? "form.unexpected" : "admin.signIn.loading")}
      </p>
    );
  }
  const all = categories.data;
  const active = all.filter((c) => !c.archived);
  const tops = active.filter((c) => !c.parentId);
  const category = active.find((c) => c.id === chosen) ?? tops[0];
  return (
    <div className="grid gap-4 lg:grid-cols-[minmax(0,380px)_minmax(0,1fr)] lg:items-start">
      <div className="flex flex-col gap-4">
        <TopLevelList tops={tops} all={active} chosen={category} onChoose={setChosen} />
        <ArchivedList categories={all.filter((c) => c.archived)} all={all} />
      </div>
      <div className="flex flex-col gap-4">
        {category ? (
          <CategoryCard
            key={`${category.id}-${category.version}`}
            category={category}
            all={active}
            onChoose={setChosen}
          />
        ) : (
          <Card title={t("admin.catalog.categories")}>
            <Note>{t("admin.catalog.noCategories")}</Note>
          </Card>
        )}
        <RegisterPreview tops={tops} />
      </div>
    </div>
  );
}

/** The ids of the active categories under a parent ("" for the top level), in order. */
const siblingsOf = (all: readonly Category[], parentId: string) =>
  all.filter((c) => (c.parentId ?? "") === parentId);

/** Up and down buttons that save a new order for one category's siblings. */
function MoveButtons({ category, siblings }: { category: Category; siblings: Category[] }) {
  const { t } = useTranslation();
  const queryClient = useQueryClient();
  const [error, show, clear] = useProblem();
  const [busy, setBusy] = useState(false);
  const ids = siblings.map((c) => c.id ?? "");
  const at = ids.indexOf(category.id ?? "");
  async function move(by: number) {
    setBusy(true);
    clear();
    try {
      await orderCategories(category.parentId ?? "", moved(ids, category.id ?? "", by));
    } catch (failure) {
      show(failure);
    } finally {
      await queryClient.invalidateQueries({ queryKey: catalogKeys.categories });
      setBusy(false);
    }
  }
  return (
    <span className="flex flex-none items-center gap-1">
      <Button
        variant="ghost"
        size="sm"
        disabled={busy || at <= 0}
        aria-label={t("admin.catalog.moveUp", { name: category.name })}
        onClick={() => void move(-1)}
      >
        <ArrowUp size={16} aria-hidden />
      </Button>
      <Button
        variant="ghost"
        size="sm"
        disabled={busy || at < 0 || at >= ids.length - 1}
        aria-label={t("admin.catalog.moveDown", { name: category.name })}
        onClick={() => void move(1)}
      >
        <ArrowDown size={16} aria-hidden />
      </Button>
      <Problem error={error} />
    </span>
  );
}

function TopLevelList({
  tops,
  all,
  chosen,
  onChoose,
}: {
  tops: Category[];
  all: Category[];
  chosen: Category | undefined;
  onChoose: (id: string | undefined) => void;
}) {
  const { t } = useTranslation();
  const mayEdit = useMayEdit();
  const chosenTop = chosen?.parentId ?? chosen?.id;
  return (
    <Card
      title={t("admin.catalog.categories")}
      action={
        mayEdit && <AddCategoryButton tops={tops} onAdded={(category) => onChoose(category.id)} />
      }
    >
      {tops.length === 0 ? (
        <Note>{t("admin.catalog.noCategories")}</Note>
      ) : (
        <ul className="flex flex-col gap-2">
          {tops.map((top) => {
            const subs = siblingsOf(all, top.id ?? "").length;
            return (
              <li key={top.id} className="flex items-center gap-2">
                <button
                  type="button"
                  aria-pressed={top.id === chosenTop}
                  onClick={() => onChoose(top.id)}
                  className={cx(
                    "flex min-w-0 flex-1 items-center gap-3 rounded-control border px-4 py-3 text-left text-sm",
                    top.id === chosenTop
                      ? "border-primary bg-primary-tint"
                      : "border-border hover:bg-hover",
                  )}
                >
                  <Swatch colour={top.colour} />
                  <span className="flex min-w-0 flex-col">
                    <b className="truncate font-semibold text-fg">{top.name}</b>
                    <span className="text-fg-muted">
                      {t("admin.catalog.subCount", { count: subs })}
                    </span>
                  </span>
                </button>
                {mayEdit && <MoveButtons category={top} siblings={tops} />}
              </li>
            );
          })}
        </ul>
      )}
      <Note>{t("admin.catalog.orderNote")}</Note>
    </Card>
  );
}

function AddCategoryButton({
  tops,
  parentId = "",
  label,
  onAdded,
}: {
  tops: Category[];
  parentId?: string;
  label?: string;
  onAdded: (category: Category) => void;
}) {
  const { t } = useTranslation();
  const toast = useToast();
  const queryClient = useQueryClient();
  const [open, setOpen] = useState(false);
  const defaults = { name: "", parentId, colour: "" };
  const form = useZodForm(
    z.object({ name: z.string().trim().min(1).max(60), parentId: z.string(), colour: z.string() }),
    { defaultValues: defaults },
  );
  const title = label ?? t("admin.catalog.addCategory");

  async function submit(values: { name: string; parentId: string; colour: string }) {
    const added = await addCategory(values);
    await queryClient.invalidateQueries({ queryKey: catalogKeys.categories });
    setOpen(false);
    form.reset(defaults);
    if (added) {
      onAdded(added);
      toast({ title: t("admin.catalog.categoryAdded", { name: added.name }) });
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
        <Button variant="secondary" size="sm" onClick={() => setOpen(true)}>
          <Plus size={16} aria-hidden />
          {title}
        </Button>
      </DialogTrigger>
      <DialogContent title={title}>
        <Form form={form} onSubmit={submit}>
          <FormTextField
            name="name"
            label={t("admin.catalog.name")}
            placeholder="Pain relief"
            maxLength={60}
            autoFocus
          />
          <ParentSelect form={form} tops={tops} />
          <ColourField form={form} />
          <FormError />
          <DialogFooter>
            <DialogClose asChild>
              <Button variant="secondary">{t("admin.branches.cancel")}</Button>
            </DialogClose>
            <FormSubmit>{title}</FormSubmit>
          </DialogFooter>
        </Form>
      </DialogContent>
    </Dialog>
  );
}

type CategoryForm = ReturnType<typeof useCategoryForm>;

function useCategoryForm(category: Category) {
  return useZodForm(
    z.object({ name: z.string().trim().min(1).max(60), parentId: z.string(), colour: z.string() }),
    {
      defaultValues: {
        name: category.name ?? "",
        parentId: category.parentId ?? "",
        colour: category.colour ?? "",
      },
    },
  );
}

/** Where the category sits: the top level, or under a top-level category. */
function ParentSelect({
  form,
  tops,
  self,
  locked,
}: {
  form: Pick<CategoryForm, "register" | "formState">;
  tops: Category[];
  self?: Category;
  locked?: boolean;
}) {
  const { t } = useTranslation();
  const id = useId();
  return (
    <div className="flex flex-col gap-1.5">
      <label htmlFor={id} className="text-[13px] font-medium text-fg-muted">
        {t("admin.catalog.parent")}
      </label>
      <select
        id={id}
        disabled={locked}
        className="h-12 rounded-control border border-border bg-surface px-3 text-[15px] text-fg"
        // React sets up a select after the form does, so it needs its starting value itself.
        defaultValue={form.formState.defaultValues?.parentId ?? ""}
        {...form.register("parentId")}
      >
        <option value="">{t("admin.catalog.topLevel")}</option>
        {tops
          .filter((top) => top.id !== self?.id)
          .map((top) => (
            <option key={top.id} value={top.id}>
              {t("admin.catalog.under", { name: top.name })}
            </option>
          ))}
      </select>
      {locked && <span className="text-xs text-fg-muted">{t("admin.catalog.parentLocked")}</span>}
    </div>
  );
}

/** The register button's colour: the default, or one of the quick-key colours. */
function ColourField({ form }: { form: Pick<CategoryForm, "register"> }) {
  const { t } = useTranslation();
  const choices = [{ key: "default", hex: "" } as const, ...COLOURS];
  return (
    <fieldset className="flex flex-col gap-1.5">
      <legend className="mb-1.5 text-[13px] font-medium text-fg-muted">
        {t("admin.catalog.colour")}
      </legend>
      <div className="flex flex-wrap gap-2">
        {choices.map((choice) => (
          <label
            key={choice.key}
            className="relative flex h-10 w-10 cursor-pointer items-center justify-center rounded-control border border-border has-[:checked]:border-primary has-[:checked]:ring-2 has-[:checked]:ring-primary has-[:focus-visible]:outline has-[:focus-visible]:outline-2"
          >
            <input
              type="radio"
              value={choice.hex}
              className="sr-only"
              aria-label={t(`admin.catalog.colours.${choice.key}`)}
              {...form.register("colour")}
            />
            <Swatch colour={choice.hex || undefined} size={22} />
          </label>
        ))}
      </div>
    </fieldset>
  );
}

function CategoryCard({
  category,
  all,
  onChoose,
}: {
  category: Category;
  all: Category[];
  onChoose: (id: string | undefined) => void;
}) {
  const { t } = useTranslation();
  const toast = useToast();
  const queryClient = useQueryClient();
  const mayEdit = useMayEdit();
  const form = useCategoryForm(category);
  const [error, show, clear] = useProblem();
  const tops = siblingsOf(all, "");
  const subs = category.parentId ? [] : siblingsOf(all, category.id ?? "");
  const parent = all.find((c) => c.id === category.parentId);

  async function submit(values: { name: string; parentId: string; colour: string }) {
    const saved = await saveCategory(category, values);
    await queryClient.invalidateQueries({ queryKey: catalogKeys.categories });
    if (saved) toast({ title: t("admin.catalog.categorySaved", { name: saved.name }) });
  }

  async function archive() {
    clear();
    try {
      await saveCategory(category, { archived: true });
      toast({ title: t("admin.catalog.archived", { name: category.name }) });
      onChoose(category.parentId);
    } catch (failure) {
      show(failure);
    } finally {
      await queryClient.invalidateQueries({ queryKey: catalogKeys.categories });
    }
  }

  const title = parent ? `${parent.name} › ${category.name}` : (category.name ?? "");
  if (!mayEdit) {
    return (
      <Card title={title}>
        <SubList subs={subs} onChoose={onChoose} />
        <Note>{t("admin.catalog.editorsChange")}</Note>
      </Card>
    );
  }
  return (
    <Card title={title}>
      <Form form={form} onSubmit={submit}>
        <FormTextField name="name" label={t("admin.catalog.name")} maxLength={60} />
        <ParentSelect form={form} tops={tops} self={category} locked={subs.length > 0} />
        <ColourField form={form} />
        <FormError />
        <div className="flex flex-wrap justify-between gap-2">
          <Button
            variant="danger-outline"
            disabled={subs.length > 0}
            onClick={() => void archive()}
          >
            {t("admin.catalog.archive")}
          </Button>
          <span className="flex gap-2">
            <Button
              variant="secondary"
              disabled={!form.formState.isDirty}
              onClick={() => form.reset()}
            >
              {t("admin.business.discard")}
            </Button>
            <FormSubmit disabled={!form.formState.isDirty}>{t("admin.catalog.save")}</FormSubmit>
          </span>
        </div>
      </Form>
      <Problem error={error} />
      {subs.length > 0 && <Note>{t("admin.catalog.archiveSubsFirst")}</Note>}
      <Note>{t("admin.catalog.archiveNote")}</Note>
      {!category.parentId && (
        <div className="flex flex-col gap-3 border-t border-divider pt-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h3 className="text-sm font-semibold text-fg">{t("admin.catalog.subcategories")}</h3>
            <AddCategoryButton
              tops={tops}
              parentId={category.id ?? ""}
              label={t("admin.catalog.addSubcategory")}
              onAdded={() => undefined}
            />
          </div>
          <SubList subs={subs} onChoose={onChoose} movable />
        </div>
      )}
    </Card>
  );
}

function SubList({
  subs,
  onChoose,
  movable,
}: {
  subs: Category[];
  onChoose: (id: string | undefined) => void;
  movable?: boolean;
}) {
  const { t } = useTranslation();
  if (subs.length === 0) return <Note>{t("admin.catalog.noSubcategories")}</Note>;
  return (
    <ul aria-label={t("admin.catalog.subcategories")} className="flex flex-col gap-2">
      {subs.map((sub) => (
        <li key={sub.id} className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => onChoose(sub.id)}
            className="flex min-w-0 flex-1 items-center gap-3 rounded-control border border-border px-4 py-2.5 text-left text-sm hover:bg-hover"
          >
            <Swatch colour={sub.colour} />
            <span className="truncate font-medium text-fg">{sub.name}</span>
          </button>
          {movable && <MoveButtons category={sub} siblings={subs} />}
        </li>
      ))}
    </ul>
  );
}

function ArchivedList({ categories, all }: { categories: Category[]; all: Category[] }) {
  const { t } = useTranslation();
  const mayEdit = useMayEdit();
  const queryClient = useQueryClient();
  const toast = useToast();
  const [error, show, clear] = useProblem();
  if (categories.length === 0) return null;
  async function restore(category: Category) {
    clear();
    try {
      await saveCategory(category, { archived: false });
      toast({ title: t("admin.catalog.restored", { name: category.name }) });
    } catch (failure) {
      show(failure);
    } finally {
      await queryClient.invalidateQueries({ queryKey: catalogKeys.categories });
    }
  }
  return (
    <Card title={t("admin.catalog.archivedTitle")}>
      <ul className="flex flex-col gap-2">
        {categories.map((category) => {
          const parent = all.find((c) => c.id === category.parentId);
          return (
            <li key={category.id} className="flex items-center justify-between gap-2 text-sm">
              <span className="min-w-0 truncate text-fg-muted">
                {parent ? `${parent.name} › ${category.name}` : category.name}
              </span>
              {mayEdit && (
                <Button variant="ghost" size="sm" onClick={() => void restore(category)}>
                  {t("admin.catalog.restore")}
                </Button>
              )}
            </li>
          );
        })}
      </ul>
      <Problem error={error} />
    </Card>
  );
}

/** The top-level categories as the register will show its category buttons. */
function RegisterPreview({ tops }: { tops: Category[] }) {
  const { t } = useTranslation();
  if (tops.length === 0) return null;
  return (
    <Card title={t("admin.catalog.preview")}>
      <ul aria-label={t("admin.catalog.preview")} className="flex flex-wrap gap-2">
        <li className="rounded-full border border-border px-3 py-1.5 text-sm font-medium text-fg">
          {t("admin.catalog.all")}
        </li>
        {tops.map((top) => (
          <li
            key={top.id}
            className="flex items-center gap-2 rounded-full border border-border px-3 py-1.5 text-sm font-medium text-fg"
          >
            <Swatch colour={top.colour} size={10} />
            {top.name}
          </li>
        ))}
      </ul>
      <Note>{t("admin.catalog.previewNote")}</Note>
    </Card>
  );
}

// ---- Brands ----------------------------------------------------------------------------------------

function BrandsTab() {
  const { t } = useTranslation();
  const brands = useBrands();
  const mayEdit = useMayEdit();
  const [search, setSearch] = useState("");
  if (!brands.data) {
    return (
      <p className="text-sm text-fg-muted">
        {t(brands.isError ? "form.unexpected" : "admin.signIn.loading")}
      </p>
    );
  }
  const query = search.trim().toLowerCase();
  const shown = [...brands.data]
    .filter((b) => !query || (b.name ?? "").toLowerCase().includes(query))
    .sort((a, b) => Number(a.archived) - Number(b.archived));
  const activeCount = brands.data.filter((b) => !b.archived).length;
  return (
    <Card
      title={t("admin.catalog.brandsTitle", { count: activeCount })}
      action={mayEdit && <BrandDialog />}
    >
      <TextField
        label={t("admin.catalog.searchBrands")}
        type="search"
        value={search}
        onChange={(event) => setSearch(event.target.value)}
      />
      {shown.length === 0 ? (
        <Note>{t(query ? "admin.catalog.noBrandsFound" : "admin.catalog.noBrands")}</Note>
      ) : (
        <ul
          aria-label={t("admin.catalog.tabs.brands")}
          className="flex flex-col divide-y divide-divider"
        >
          {shown.map((brand) => (
            <BrandRow key={`${brand.id}-${brand.version}`} brand={brand} mayEdit={mayEdit} />
          ))}
        </ul>
      )}
      <Note>{t("admin.catalog.brandNote")}</Note>
    </Card>
  );
}

function BrandRow({ brand, mayEdit }: { brand: Brand; mayEdit: boolean }) {
  const { t } = useTranslation();
  const toast = useToast();
  const queryClient = useQueryClient();
  const [error, show, clear] = useProblem();
  async function setArchived(archived: boolean) {
    clear();
    try {
      await saveBrand(brand, { archived });
      toast({
        title: t(archived ? "admin.catalog.archived" : "admin.catalog.restored", {
          name: brand.name,
        }),
      });
    } catch (failure) {
      show(failure);
    } finally {
      await queryClient.invalidateQueries({ queryKey: catalogKeys.brands });
    }
  }
  return (
    <li className="flex flex-wrap items-center justify-between gap-2 py-2.5 text-sm">
      <span className={cx("font-medium", brand.archived ? "text-fg-muted" : "text-fg")}>
        {brand.name}
        {brand.archived && (
          <span className="ml-2 text-xs font-normal">{t("admin.catalog.archivedTag")}</span>
        )}
      </span>
      {mayEdit && (
        <span className="flex gap-1">
          {!brand.archived && <BrandDialog brand={brand} />}
          <Button variant="ghost" size="sm" onClick={() => void setArchived(!brand.archived)}>
            {t(brand.archived ? "admin.catalog.restore" : "admin.catalog.archive")}
          </Button>
        </span>
      )}
      <Problem error={error} />
    </li>
  );
}

/** Adds a brand, or renames the one given. */
function BrandDialog({ brand }: { brand?: Brand }) {
  const { t } = useTranslation();
  const toast = useToast();
  const queryClient = useQueryClient();
  const [open, setOpen] = useState(false);
  const defaults = { name: brand?.name ?? "" };
  const form = useZodForm(z.object({ name: z.string().trim().min(1).max(100) }), {
    defaultValues: defaults,
  });
  const title = brand ? t("admin.catalog.renameBrand") : t("admin.catalog.addBrand");

  async function submit(values: { name: string }) {
    const saved = brand ? await saveBrand(brand, values) : await addBrand(values.name);
    await queryClient.invalidateQueries({ queryKey: catalogKeys.brands });
    setOpen(false);
    form.reset(defaults);
    if (saved) {
      toast({
        title: t(brand ? "admin.catalog.brandSaved" : "admin.catalog.brandAdded", {
          name: saved.name,
        }),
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
        {brand ? (
          <Button
            variant="ghost"
            size="sm"
            aria-label={t("admin.catalog.renameNamed", { name: brand.name })}
            onClick={() => setOpen(true)}
          >
            {t("admin.catalog.rename")}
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
          <FormTextField
            name="name"
            label={t("admin.catalog.name")}
            placeholder="Anchor"
            maxLength={100}
            autoFocus
          />
          <FormError />
          <DialogFooter>
            <DialogClose asChild>
              <Button variant="secondary">{t("admin.branches.cancel")}</Button>
            </DialogClose>
            <FormSubmit>{title}</FormSubmit>
          </DialogFooter>
        </Form>
      </DialogContent>
    </Dialog>
  );
}
