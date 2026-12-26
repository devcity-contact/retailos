// A-80 Business profile (ADMA-05, ../Doc/ui-screens.html; prototype #business): the shop's name,
// address, phone and VAT number, which receipts and tax invoices print; its logo; its plan with
// what it allows and what is used; the industry modules; and the region, which can't change.
import { ApiError } from "@retailos/api-client";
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
import { ImageUp } from "lucide-react";
import { useRef, useState, type ReactNode } from "react";
import { z } from "zod";
import { keys, saveTenant, useTenant, type Tenant } from "../onboarding/api";
import { useSession } from "../session";
import {
  LOGO_MAX_BYTES,
  LOGO_TYPES,
  MODULES,
  planKey,
  switchModule,
  uploadLogo,
  useLogo,
  usePlan,
  type Module,
  type Plan,
} from "./api";

/** A Sri Lankan VAT number as the server takes it (BIZ-02); empty for a shop not registered. */
const VAT_NUMBER = /^\d{9}-\d{4}$/;

export function BusinessPage() {
  const { t } = useTranslation();
  const tenant = useTenant();
  if (!tenant.data) {
    return <p className="text-sm text-fg-muted">{t("admin.signIn.loading")}</p>;
  }
  return (
    <div className="grid gap-4 lg:grid-cols-[minmax(0,1fr)_minmax(0,400px)] lg:items-start">
      <div className="flex flex-col gap-4">
        <CompanyCard tenant={tenant.data} />
        <ModulesCard tenant={tenant.data} />
        <RegionCard tenant={tenant.data} />
      </div>
      <div className="flex flex-col gap-4">
        <PlanCard />
        <LogoCard tenant={tenant.data} />
      </div>
    </div>
  );
}

function Card({ title, children }: { title: string; children: ReactNode }) {
  const id = `card-${title.replace(/\W+/g, "-").toLowerCase()}`;
  return (
    <section
      aria-labelledby={id}
      className="flex flex-col gap-4 rounded-card border border-divider bg-surface p-5 shadow-card md:p-6"
    >
      <h2 id={id} className="text-base font-semibold text-fg">
        {title}
      </h2>
      {children}
    </section>
  );
}

function Note({ children }: { children: ReactNode }) {
  return <p className="text-sm text-fg-muted">{children}</p>;
}

// ---- Company -------------------------------------------------------------------------------------

function CompanyCard({ tenant }: { tenant: Tenant }) {
  const { t } = useTranslation();
  const toast = useToast();
  const queryClient = useQueryClient();
  const form = useZodForm(
    z.object({
      name: z.string().trim().min(1).max(200),
      address: z.string().trim().max(500),
      phone: z.string().trim().max(40),
      vatNumber: z
        .string()
        .trim()
        .refine((v) => v === "" || VAT_NUMBER.test(v), t("admin.onboarding.tax.format")),
    }),
    {
      defaultValues: {
        name: tenant.name ?? "",
        address: tenant.address ?? "",
        phone: tenant.phone ?? "",
        vatNumber: tenant.vatNumber ?? "",
      },
    },
  );

  async function submit(values: {
    name: string;
    address: string;
    phone: string;
    vatNumber: string;
  }) {
    const saved = await saveTenant(tenant, values);
    if (saved) queryClient.setQueryData(keys.tenant, saved);
    form.reset(values);
    toast({ title: t("admin.business.saved") });
  }

  return (
    <Card title={t("admin.business.company")}>
      <Form form={form} onSubmit={submit}>
        <FormTextField name="name" label={t("admin.signUp.businessName")} />
        <FormTextField
          name="address"
          label={t("admin.business.address")}
          autoComplete="street-address"
        />
        <div className="grid gap-4 sm:grid-cols-2">
          <FormTextField
            name="phone"
            label={t("admin.business.phone")}
            type="tel"
            inputMode="tel"
          />
          <FormTextField
            name="vatNumber"
            label={t("admin.business.vatNumber")}
            hint={t("admin.business.vatHint")}
            placeholder="114128890-7000"
            inputMode="numeric"
            maxLength={14}
          />
        </div>
        <Note>{t("admin.business.printed")}</Note>
        <FormError />
        <div className="flex justify-end gap-2">
          <Button
            variant="secondary"
            disabled={!form.formState.isDirty}
            onClick={() => form.reset()}
          >
            {t("admin.business.discard")}
          </Button>
          <FormSubmit disabled={!form.formState.isDirty}>{t("admin.business.save")}</FormSubmit>
        </div>
      </Form>
    </Card>
  );
}

// ---- Plan ----------------------------------------------------------------------------------------

function PlanCard() {
  const { t, i18n } = useTranslation();
  const plan = usePlan();
  const date = (iso: string | undefined) =>
    iso
      ? new Date(`${iso}T00:00:00`).toLocaleDateString(i18n.language, {
          day: "numeric",
          month: "short",
          year: "numeric",
        })
      : "";
  if (!plan.data) {
    return (
      <Card title={t("admin.business.plan")}>
        <Note>{t(plan.isError ? "form.unexpected" : "admin.signIn.loading")}</Note>
      </Card>
    );
  }
  const p: Plan = plan.data;
  const limits = p.limits ?? {};
  const rows = [
    ["branches", limits.branches],
    ["registers", limits.registers],
    ["users", limits.users],
    ["products", limits.products],
  ] as const;
  return (
    <Card title={t("admin.business.plan")}>
      <div className="flex flex-wrap items-baseline justify-between gap-2">
        <b className="text-lg font-semibold text-fg">{planName(p.plan)}</b>
        <StatusLine plan={p} date={date} />
      </div>
      <dl className="flex flex-col gap-3">
        {rows.map(([key, limit]) => (
          <Usage
            key={key}
            label={t(`admin.business.limits.${key}`)}
            used={limit?.used}
            allowed={limit?.allowed}
          />
        ))}
      </dl>
      {rows.some(
        ([, l]) => l?.allowed !== undefined && l.used !== undefined && l.used >= l.allowed,
      ) && <Note>{t("admin.business.atLimit")}</Note>}
    </Card>
  );
}

const planName = (plan: string | undefined) =>
  plan ? plan.charAt(0) + plan.slice(1).toLowerCase() : "";

function StatusLine({ plan, date }: { plan: Plan; date: (iso: string | undefined) => string }) {
  const { t } = useTranslation();
  const [text, tone] =
    plan.status === "TRIAL"
      ? [
          t("admin.business.trial", {
            plan: planName(plan.effectivePlan),
            date: date(plan.trialEndsOn),
          }),
          "info",
        ]
      : plan.status === "GRACE"
        ? [t("admin.business.grace", { date: date(plan.graceEndsOn) }), "warn"]
        : plan.status === "ACTIVE"
          ? [
              plan.paidUntil ? t("admin.business.paidUntil", { date: date(plan.paidUntil) }) : "",
              "ok",
            ]
          : [t("admin.business.locked"), "error"];
  if (!text) return null;
  return (
    <span
      className={cx(
        "rounded-full px-2.5 py-1 text-xs font-semibold",
        tone === "info" && "bg-primary-tint text-primary-text",
        tone === "warn" && "bg-warning-tint text-warning-text",
        tone === "ok" && "bg-subtle text-fg-muted",
        tone === "error" && "bg-error-tint text-error-text",
      )}
    >
      {text}
    </span>
  );
}

function Usage({ label, used, allowed }: { label: string; used?: number; allowed?: number }) {
  const { t } = useTranslation();
  const share = allowed && used !== undefined ? Math.min(1, used / allowed) : 0;
  return (
    <div className="flex flex-col gap-1">
      <div className="flex justify-between text-sm">
        <dt className="text-fg">{label}</dt>
        <dd className="font-medium text-fg">
          {allowed === undefined
            ? used === undefined
              ? t("admin.business.unlimited")
              : t("admin.business.usedUnlimited", { used })
            : t("admin.business.usedOf", { used: used ?? 0, allowed })}
        </dd>
      </div>
      {allowed !== undefined && (
        <div className="h-1.5 overflow-hidden rounded-full bg-subtle" aria-hidden>
          <div
            className={cx("h-full rounded-full", share >= 1 ? "bg-warning" : "bg-primary")}
            style={{ width: `${Math.round(share * 100)}%` }}
          />
        </div>
      )}
    </div>
  );
}

// ---- Logo ----------------------------------------------------------------------------------------

function LogoCard({ tenant }: { tenant: Tenant }) {
  const { t } = useTranslation();
  const toast = useToast();
  const queryClient = useQueryClient();
  const image = useLogo(tenant.logoUrl);
  const input = useRef<HTMLInputElement>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function upload(file: File) {
    setError(null);
    if (!LOGO_TYPES.includes(file.type)) return setError(t("admin.business.logoType"));
    if (file.size > LOGO_MAX_BYTES) return setError(t("admin.business.logoSize"));
    setBusy(true);
    try {
      await uploadLogo(file);
      await queryClient.invalidateQueries({ queryKey: keys.tenant });
      toast({ title: t("admin.business.logoSaved") });
    } catch (failure) {
      setError(problemText(failure) ?? t("form.unexpected"));
    } finally {
      setBusy(false);
      if (input.current) input.current.value = "";
    }
  }

  return (
    <Card title={t("admin.business.logo")}>
      <div className="grid h-32 place-items-center rounded-control border border-dashed border-border bg-subtle p-3">
        {image ? (
          <img
            src={image}
            alt={t("admin.business.logoAlt")}
            className="max-h-full max-w-full object-contain"
          />
        ) : (
          <span className="text-sm text-fg-muted">{t("admin.business.noLogo")}</span>
        )}
      </div>
      <input
        ref={input}
        type="file"
        accept={LOGO_TYPES.join(",")}
        className="sr-only"
        aria-label={t("admin.business.chooseLogo")}
        onChange={(event) => {
          const file = event.target.files?.[0];
          if (file) void upload(file);
        }}
      />
      <Button variant="secondary" disabled={busy} onClick={() => input.current?.click()}>
        <ImageUp size={18} aria-hidden />
        {t(tenant.logoUrl ? "admin.business.replaceLogo" : "admin.business.uploadLogo")}
      </Button>
      {error && (
        <p role="alert" className="text-sm font-semibold text-error-text">
          {error}
        </p>
      )}
      <Note>{t("admin.business.logoHint")}</Note>
    </Card>
  );
}

/** A refusal's words: a field error's message, or the problem's title and detail. */
function problemText(failure: unknown): string | null {
  if (!(failure instanceof ApiError)) return null;
  const { problem } = failure;
  return problem.errors[0]?.message ?? [problem.title, problem.detail].filter(Boolean).join(": ");
}

// ---- Industry modules ----------------------------------------------------------------------------

function ModulesCard({ tenant }: { tenant: Tenant }) {
  const { t } = useTranslation();
  const queryClient = useQueryClient();
  const mayChange = useSession().can({ anyOf: ["tenant.modules"], where: "all" });
  const enabled = tenant.enabledModules ?? [];
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState<Module | null>(null);

  async function change(module: Module, on: boolean) {
    setError(null);
    setBusy(module);
    try {
      await switchModule(module, on);
    } catch (failure) {
      setError(problemText(failure) ?? t("form.unexpected"));
    } finally {
      setBusy(null);
      await queryClient.invalidateQueries({ queryKey: keys.tenant });
      await queryClient.invalidateQueries({ queryKey: planKey });
    }
  }

  return (
    <Card title={t("admin.business.modules")}>
      <Note>{t("admin.business.modulesLead")}</Note>
      <div className="flex flex-col gap-2">
        {MODULES.map((module) => (
          <label
            key={module}
            className="flex items-start gap-3 rounded-control border border-border p-3 text-sm"
          >
            <input
              type="checkbox"
              role="switch"
              checked={enabled.includes(module)}
              disabled={!mayChange || busy !== null}
              onChange={(event) => void change(module, event.target.checked)}
              className="mt-0.5 size-4 accent-primary"
            />
            <span className="flex flex-col gap-0.5">
              <b className="font-semibold text-fg">
                {t(
                  module === "PHARMACY"
                    ? "admin.onboarding.business.pharmacy"
                    : "admin.onboarding.business.grocery",
                )}
              </b>
              <span className="text-fg-muted">
                {t(
                  module === "PHARMACY"
                    ? "admin.onboarding.business.pharmacyDetail"
                    : "admin.onboarding.business.groceryDetail",
                )}
              </span>
            </span>
          </label>
        ))}
      </div>
      {!mayChange && <Note>{t("admin.business.modulesOwner")}</Note>}
      {error && (
        <p role="alert" className="text-sm font-semibold text-error-text">
          {error}
        </p>
      )}
    </Card>
  );
}

// ---- Region --------------------------------------------------------------------------------------

function RegionCard({ tenant }: { tenant: Tenant }) {
  const { t } = useTranslation();
  return (
    <Card title={t("admin.business.region")}>
      <dl className="grid grid-cols-[auto_1fr] gap-x-6 gap-y-2 text-sm">
        <dt className="text-fg-muted">{t("admin.business.currency")}</dt>
        <dd className="text-fg">{t("admin.business.lkr")}</dd>
        <dt className="text-fg-muted">{t("admin.business.timeZone")}</dt>
        <dd className="text-fg">{tenant.timeZone ?? "Asia/Colombo"}</dd>
      </dl>
    </Card>
  );
}
