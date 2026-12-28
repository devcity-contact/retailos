// A-84 Receipts & templates (ADMA-09, ../Doc/ui-screens.html; prototype #receipts): the header
// and footer lines, what a receipt prints, its languages and paper, with a live preview of a
// sample receipt. Saved as one template for every register (BIZ-03); for someone with
// tenant.settings in every branch, as PUT /api/v1/tenant/settings requires.
import { useTranslation } from "@retailos/i18n";
import {
  Button,
  cx,
  Form,
  FormError,
  FormSubmit,
  FormTextField,
  useToast,
  useZodForm,
} from "@retailos/ui";
import { useQueryClient } from "@tanstack/react-query";
import { Link } from "@tanstack/react-router";
import { useId, useState, type ComponentProps, type ReactNode } from "react";
import { z } from "zod";
import { useLogo } from "../business/api";
import { useTenant, type Tenant } from "../onboarding/api";
import { useSession } from "../session";
import { Card, Note } from "../shell/page";
import {
  INVOICE_PAPER,
  LANGUAGES,
  LINE,
  PAPER,
  saveReceiptSettings,
  settingsKey,
  useReceiptSettings,
  type ReceiptSettings,
} from "./api";
import { lineWidth, receiptText } from "./preview";

const text = z.string().trim().max(LINE);
const schema = z.object({
  headerLine1: text,
  headerLine2: text,
  phone: text,
  returnPolicy: text,
  footer: text,
  printLogo: z.boolean(),
  printCashier: z.boolean(),
  printVatBreakdown: z.boolean(),
  printBarcode: z.boolean(),
  printQr: z.boolean(),
  languages: z.enum(LANGUAGES),
  paperWidth: z.enum(PAPER),
  taxInvoicePaper: z.enum(INVOICE_PAPER),
});
type Values = z.infer<typeof schema>;

const oneOf = <T extends string>(choices: readonly T[], value: string | undefined, or: T): T =>
  choices.find((choice) => choice === value) ?? or;

function valuesOf(settings: ReceiptSettings): Values {
  return {
    headerLine1: settings.headerLine1 ?? "",
    headerLine2: settings.headerLine2 ?? "",
    phone: settings.phone ?? "",
    returnPolicy: settings.returnPolicy ?? "",
    footer: settings.footer ?? "",
    printLogo: settings.printLogo ?? true,
    printCashier: settings.printCashier ?? true,
    printVatBreakdown: settings.printVatBreakdown ?? true,
    printBarcode: settings.printBarcode ?? true,
    printQr: settings.printQr ?? false,
    languages: oneOf(LANGUAGES, settings.languages, "EN"),
    paperWidth: oneOf(PAPER, settings.paperWidth, "80"),
    taxInvoicePaper: oneOf(INVOICE_PAPER, settings.taxInvoicePaper, "A4"),
  };
}

export function ReceiptsPage() {
  const { t } = useTranslation();
  const settings = useReceiptSettings();
  const tenant = useTenant();
  if (!settings.data || !tenant.data) {
    return (
      <p className="text-sm text-fg-muted">
        {t(settings.isError || tenant.isError ? "form.unexpected" : "admin.signIn.loading")}
      </p>
    );
  }
  return <TemplateForm key={settings.data.version} settings={settings.data} tenant={tenant.data} />;
}

function TemplateForm({ settings, tenant }: { settings: ReceiptSettings; tenant: Tenant }) {
  const { t } = useTranslation();
  const toast = useToast();
  const queryClient = useQueryClient();
  const branch = useSession().branches[0]?.code ?? "MAIN";
  const [printedAt] = useState(() => new Date());
  const form = useZodForm(schema, { defaultValues: valuesOf(settings) });
  const values = form.watch();
  const width = lineWidth(values.paperWidth);
  const dirty = form.formState.isDirty;

  async function submit(change: Values) {
    const saved = await saveReceiptSettings(settings, change);
    toast({ title: t("admin.receipts.saved") });
    if (saved) queryClient.setQueryData(settingsKey, saved);
  }

  /** A text line with its length against the paper's. */
  const line = (name: keyof Values & string, label: string, placeholder?: string) => {
    const length = String(values[name] ?? "").length;
    return (
      <FormTextField
        name={name}
        label={label}
        placeholder={placeholder}
        maxLength={LINE}
        hint={
          length > width
            ? t("admin.receipts.cut", { length, width })
            : t("admin.receipts.length", { length, width })
        }
      />
    );
  };

  return (
    <Form form={form} onSubmit={submit}>
      <div className="grid gap-4 lg:grid-cols-[minmax(0,1fr)_minmax(0,440px)] lg:items-start">
        <div className="flex flex-col gap-4">
          <Card title={t("admin.receipts.headerFooter")}>
            {line("headerLine1", t("admin.receipts.line1"), tenant.name)}
            {line("headerLine2", t("admin.receipts.line2"), tenant.address)}
            {line("phone", t("admin.business.phone"))}
            {line("returnPolicy", t("admin.receipts.policy"), t("admin.receipts.policyExample"))}
            {line("footer", t("admin.receipts.footer"), t("admin.receipts.footerExample"))}
            <Note>{t("admin.receipts.emptyHeader")}</Note>
          </Card>
          <Card title={t("admin.receipts.whatToPrint")}>
            <div className="flex flex-col gap-2">
              <Check {...form.register("printLogo")}>{t("admin.receipts.printLogo")}</Check>
              <Check {...form.register("printCashier")}>{t("admin.receipts.printCashier")}</Check>
              <Check {...form.register("printVatBreakdown")}>{t("admin.receipts.printVat")}</Check>
              <Check {...form.register("printBarcode")}>{t("admin.receipts.printBarcode")}</Check>
              <Check {...form.register("printQr")}>{t("admin.receipts.printQr")}</Check>
            </div>
          </Card>
          <Card title={t("admin.receipts.languagePaper")}>
            <div className="grid gap-4 sm:grid-cols-2">
              <Select label={t("admin.receipts.languages")} {...form.register("languages")}>
                {LANGUAGES.map((value) => (
                  <option key={value} value={value}>
                    {t(`admin.receipts.language.${value}`)}
                  </option>
                ))}
              </Select>
              <Select label={t("admin.receipts.paper")} {...form.register("paperWidth")}>
                {PAPER.map((value) => (
                  <option key={value} value={value}>
                    {t("admin.receipts.mm", { width: value })}
                  </option>
                ))}
              </Select>
            </div>
            <Select label={t("admin.receipts.invoicePaper")} {...form.register("taxInvoicePaper")}>
              <option value="A4">{t("admin.receipts.a4")}</option>
              <option value="80">{t("admin.receipts.receiptPrinter")}</option>
            </Select>
          </Card>
        </div>
        <Preview values={values} tenant={tenant} branch={branch} printedAt={printedAt} />
      </div>
      <section className="mt-4 flex flex-wrap items-center gap-3 rounded-card border border-divider bg-surface p-4 shadow-card">
        <span className="flex-1 text-sm text-fg-muted">
          {t(dirty ? "admin.receipts.toRegisters" : "admin.receipts.inUse")}
        </span>
        <FormError className="basis-full" />
        <Button variant="secondary" disabled={!dirty} onClick={() => form.reset()}>
          {t("admin.business.discard")}
        </Button>
        <FormSubmit disabled={!dirty}>{t("admin.receipts.save")}</FormSubmit>
      </section>
    </Form>
  );
}

function Check({ children, ...props }: ComponentProps<"input"> & { children: ReactNode }) {
  return (
    <label className="flex items-center gap-3 rounded-control border border-border p-3 text-sm text-fg">
      <input type="checkbox" className="size-4 accent-primary" {...props} />
      {children}
    </label>
  );
}

function Select({
  label,
  children,
  ...props
}: ComponentProps<"select"> & { label: string; children: ReactNode }) {
  const id = useId();
  return (
    <div className="flex min-w-0 flex-col gap-1.5">
      <label htmlFor={id} className="text-[13px] font-medium text-fg-muted">
        {label}
      </label>
      <select
        id={id}
        className="h-11 rounded-control border border-border bg-surface px-3 text-[15px] text-fg outline-none focus:border-2 focus:border-primary focus:px-[11px]"
        {...props}
      >
        {children}
      </select>
    </div>
  );
}

const PAPER_COLOURS = { background: "#ffffff", color: "#000000" };

function Preview({
  values,
  tenant,
  branch,
  printedAt,
}: {
  values: Values;
  tenant: Tenant;
  branch: string;
  printedAt: Date;
}) {
  const { t } = useTranslation();
  const logo = useLogo(tenant.logoUrl);
  const narrow = values.paperWidth === "58";
  const receipt = receiptText({
    ...values,
    business: {
      name: tenant.name ?? "",
      address: tenant.address ?? "",
      vatNumber: tenant.vatNumber ?? "",
    },
    receiptNumber: `${branch}-R01-000155`,
    printedAt,
  });
  return (
    <Card title={t("admin.receipts.preview")}>
      <Note>{t("admin.receipts.previewLead", { width: values.paperWidth })}</Note>
      <div className="flex justify-center rounded-control bg-subtle p-4">
        <div
          className={cx(
            "flex flex-col items-center gap-2 px-3 py-4 shadow-card",
            narrow ? "w-[260px]" : "w-[340px]",
          )}
          // Receipt paper is white with black print in the dark theme too.
          style={PAPER_COLOURS}
        >
          {values.printLogo &&
            (logo ? (
              <img
                src={logo}
                alt={t("admin.business.logoAlt")}
                className="max-h-16 max-w-[60%] object-contain grayscale"
              />
            ) : (
              <span className="rounded border border-dashed border-current px-3 py-1 text-xs opacity-60">
                {t("admin.receipts.noLogoMark")}
              </span>
            ))}
          <pre
            aria-label={t("admin.receipts.sample")}
            className="w-full overflow-hidden whitespace-pre font-mono text-[10.5px] leading-[1.35]"
          >
            {receipt}
          </pre>
        </div>
      </div>
      {values.printLogo && !tenant.logoUrl && (
        <Note>
          {t("admin.receipts.noLogo")}{" "}
          <Link to="/settings/business" className="font-semibold text-primary-text hover:underline">
            {t("admin.nav.business")}
          </Link>
        </Note>
      )}
      <Note>
        {t(
          values.taxInvoicePaper === "A4" ? "admin.receipts.invoiceA4" : "admin.receipts.invoice80",
        )}
      </Note>
    </Card>
  );
}
