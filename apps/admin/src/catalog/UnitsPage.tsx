// A-24 Units (CATL-02, ../Doc/ui-screens.html; prototype #units): the shop's units of measure,
// how finely each is counted, and whether stock is kept in it. Someone with catalog.edit adds and
// changes them; price.edit or stock.receive alone reads them. The server checks both. A unit stock
// is kept in keeps its decimals, and units are archived, never deleted. An SKU's packs (1 box =
// 10 strips) are set on the product (PUT /api/v1/skus/{id}/unit-conversions), in its editor.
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
  useToast,
  useZodForm,
} from "@retailos/ui";
import { useQueryClient } from "@tanstack/react-query";
import { Link } from "@tanstack/react-router";
import { ArrowLeft, Plus } from "lucide-react";
import { useId, useState } from "react";
import { z } from "zod";
import { useSession } from "../session";
import { Card, Note, Problem, useProblem } from "../shell/page";
import { addUnit, sample, saveUnit, unitKeys, useUnits, type Unit } from "./api";

export function UnitsPage() {
  const { t } = useTranslation();
  const units = useUnits();
  const mayEdit = useSession().can({ anyOf: ["catalog.edit"] });
  return (
    <div className="flex flex-col gap-4">
      <Link
        to="/products/categories"
        className="flex h-10 w-fit items-center gap-1.5 rounded-control px-3 text-sm font-semibold text-primary hover:bg-hover"
      >
        <ArrowLeft size={16} aria-hidden />
        {t("admin.catalog.title")}
      </Link>
      <Card title={t("admin.units.title")} action={mayEdit && <UnitDialog />}>
        {!units.data ? (
          <p className="text-sm text-fg-muted">
            {t(units.isError ? "form.unexpected" : "admin.signIn.loading")}
          </p>
        ) : (
          <ul aria-label={t("admin.units.title")} className="flex flex-col divide-y divide-divider">
            {[...units.data]
              .sort((a, b) => Number(a.archived) - Number(b.archived))
              .map((unit) => (
                <UnitRow key={`${unit.id}-${unit.version}`} unit={unit} mayEdit={mayEdit} />
              ))}
          </ul>
        )}
        <Note>{t("admin.units.inUseNote")}</Note>
        {!mayEdit && <Note>{t("admin.units.editorsChange")}</Note>}
      </Card>
      <Card title={t("admin.units.packsTitle")}>
        <Note>{t("admin.units.packsNote")}</Note>
      </Card>
    </div>
  );
}

/** "Whole numbers" or "Up to 3 decimals (1.250)". */
function useCounted() {
  const { t } = useTranslation();
  return (decimals: number) =>
    decimals === 0
      ? t("admin.units.whole")
      : t("admin.units.decimals", { count: decimals, sample: sample(decimals) });
}

function UnitRow({ unit, mayEdit }: { unit: Unit; mayEdit: boolean }) {
  const { t } = useTranslation();
  const toast = useToast();
  const queryClient = useQueryClient();
  const counted = useCounted();
  const [error, show, clear] = useProblem();
  async function setArchived(archived: boolean) {
    clear();
    try {
      await saveUnit(unit, { archived });
      toast({
        title: t(archived ? "admin.catalog.archived" : "admin.catalog.restored", {
          name: unit.name,
        }),
      });
    } catch (failure) {
      show(failure);
    } finally {
      await queryClient.invalidateQueries({ queryKey: unitKeys.units });
    }
  }
  return (
    <li className="flex flex-wrap items-center justify-between gap-3 py-3 text-sm">
      <span className="flex min-w-0 flex-col">
        <span className={cx("font-semibold", unit.archived ? "text-fg-muted" : "text-fg")}>
          {unit.name} <span className="font-mono font-normal text-fg-muted">{unit.symbol}</span>
          {unit.archived && (
            <span className="ml-2 text-xs font-normal">{t("admin.catalog.archivedTag")}</span>
          )}
          {unit.inUse && (
            <span className="ml-2 rounded-full bg-subtle px-2 py-0.5 text-xs font-medium text-fg-muted">
              {t("admin.units.inUse")}
            </span>
          )}
        </span>
        <span className="text-fg-muted">{counted(unit.decimals ?? 0)}</span>
      </span>
      {mayEdit && (
        <span className="flex gap-1">
          {!unit.archived && <UnitDialog unit={unit} />}
          <Button variant="ghost" size="sm" onClick={() => void setArchived(!unit.archived)}>
            {t(unit.archived ? "admin.catalog.restore" : "admin.catalog.archive")}
          </Button>
        </span>
      )}
      <Problem error={error} />
    </li>
  );
}

/** Adds a unit, or changes the one given. */
function UnitDialog({ unit }: { unit?: Unit }) {
  const { t } = useTranslation();
  const toast = useToast();
  const queryClient = useQueryClient();
  const counted = useCounted();
  const decimalsId = useId();
  const [open, setOpen] = useState(false);
  const defaults = {
    name: unit?.name ?? "",
    symbol: unit?.symbol ?? "",
    decimals: String(unit?.decimals ?? 0),
  };
  const form = useZodForm(
    z.object({
      name: z.string().trim().min(1).max(40),
      symbol: z.string().trim().min(1).max(10),
      decimals: z.string().optional(),
    }),
    { defaultValues: defaults },
  );
  const title = unit ? t("admin.units.change") : t("admin.units.add");
  const locked = Boolean(unit?.inUse);

  async function submit(values: { name: string; symbol: string; decimals?: string | undefined }) {
    // A unit stock is kept in keeps its decimals: its select is shown, not sent.
    const decimals = locked ? (unit?.decimals ?? 0) : Number(values.decimals ?? 0);
    const change = { name: values.name, symbol: values.symbol, decimals };
    const saved = unit ? await saveUnit(unit, change) : await addUnit(change);
    await queryClient.invalidateQueries({ queryKey: unitKeys.units });
    setOpen(false);
    form.reset(defaults);
    if (saved) {
      toast({
        title: t(unit ? "admin.units.saved" : "admin.units.added", {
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
        {unit ? (
          <Button
            variant="ghost"
            size="sm"
            aria-label={t("admin.units.changeNamed", { name: unit.name })}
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
          <div className="grid gap-4 sm:grid-cols-[minmax(0,1fr)_140px]">
            <FormTextField
              name="name"
              label={t("admin.catalog.name")}
              placeholder="Bottle"
              maxLength={40}
              autoFocus
            />
            <FormTextField
              name="symbol"
              label={t("admin.units.symbol")}
              placeholder="btl"
              maxLength={10}
            />
          </div>
          <div className="flex flex-col gap-1.5">
            <label htmlFor={decimalsId} className="text-[13px] font-medium text-fg-muted">
              {t("admin.units.counted")}
            </label>
            <select
              id={decimalsId}
              disabled={locked}
              className="h-12 rounded-control border border-border bg-surface px-3 text-[15px] text-fg"
              // React sets up a select after the form does, so it needs its starting value itself.
              defaultValue={defaults.decimals}
              {...(locked ? {} : form.register("decimals"))}
            >
              {[0, 1, 2, 3].map((decimals) => (
                <option key={decimals} value={String(decimals)}>
                  {counted(decimals)}
                </option>
              ))}
            </select>
            <span className="text-xs text-fg-muted">
              {t(locked ? "admin.units.countedLocked" : "admin.units.countedHint")}
            </span>
          </div>
          <FormError />
          <DialogFooter>
            <DialogClose asChild>
              <Button variant="secondary">{t("admin.branches.cancel")}</Button>
            </DialogClose>
            <FormSubmit>{unit ? t("admin.catalog.save") : title}</FormSubmit>
          </DialogFooter>
        </Form>
      </DialogContent>
    </Dialog>
  );
}
