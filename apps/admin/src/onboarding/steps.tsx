// The six steps of the onboarding wizard (ADMA-03, A-05; prototype #onboard). Each one saves
// through the endpoint that owns its data, then calls onDone, which records the step (BIZ-04).
import type { ApiComponents } from "@retailos/api-client";
import { LANGUAGES, useTranslation } from "@retailos/i18n";
import { Button, Form, FormError, FormSubmit, FormTextField, useZodForm } from "@retailos/ui";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { Lock } from "lucide-react";
import { useState } from "react";
import { z } from "zod";
import { api } from "../auth/api";
import { Notice } from "../auth/parts";
import { ifMatch, keys, saveTenant, useBranches, useTenant, type Branch } from "./api";
import { Choice, SelectField } from "./fields";

export interface StepProps {
  onDone: (status: "DONE" | "SKIPPED") => Promise<void>;
}

function StepHeading({ title, lead }: { title: string; lead?: string }) {
  return (
    <div className="flex flex-col gap-1.5">
      <h2 className="text-xl font-semibold text-fg">{title}</h2>
      {lead && <p className="text-sm text-fg-muted">{lead}</p>}
    </div>
  );
}

function Loading() {
  const { t } = useTranslation();
  return <p className="text-sm text-fg-muted">{t("admin.signIn.loading")}</p>;
}

/** Industry modules (BIZ-05): what the shop sells turns on its module; general retail is the core. */
type Kind = "GENERAL" | "PHARMACY" | "GROCERY";
const MODULES = ["PHARMACY", "GROCERY"] as const;

// ---- 1. Business -------------------------------------------------------------------------------

export function BusinessStep({ onDone }: StepProps) {
  const tenant = useTenant();
  if (!tenant.data) return <Loading />;
  return <BusinessForm tenant={tenant.data} onDone={onDone} />;
}

function BusinessForm({
  tenant,
  onDone,
}: StepProps & { tenant: ApiComponents["schemas"]["BusinessProfileView"] }) {
  const { t } = useTranslation();
  const queryClient = useQueryClient();
  const enabled = tenant.enabledModules ?? [];
  const [kind, setKind] = useState<Kind>(
    enabled.includes("PHARMACY") ? "PHARMACY" : enabled.includes("GROCERY") ? "GROCERY" : "GENERAL",
  );
  const form = useZodForm(
    z.object({
      name: z.string().trim().min(1).max(200),
      phone: z.string().trim().max(40),
      address: z.string().trim().max(500),
    }),
    {
      defaultValues: {
        name: tenant.name ?? "",
        phone: tenant.phone ?? "",
        address: tenant.address ?? "",
      },
    },
  );

  async function submit(values: { name: string; phone: string; address: string }) {
    const saved = await saveTenant(tenant, values);
    if (saved) queryClient.setQueryData(keys.tenant, saved);
    for (const module of MODULES) {
      const wanted = kind === module;
      if (wanted !== enabled.includes(module)) {
        await api.PUT("/api/v1/tenant/modules/{key}", {
          params: { path: { key: module } },
          body: { enabled: wanted },
        });
      }
    }
    await queryClient.invalidateQueries({ queryKey: keys.tenant });
    await onDone("DONE");
  }

  return (
    <>
      <StepHeading
        title={t("admin.onboarding.business.title")}
        lead={t("admin.onboarding.business.lead")}
      />
      <Form form={form} onSubmit={submit}>
        <FormTextField name="name" label={t("admin.signUp.businessName")} autoFocus />
        <Choice<Kind>
          label={t("admin.onboarding.business.kind")}
          name="kind"
          value={kind}
          onChange={setKind}
          options={[
            {
              value: "GENERAL",
              label: t("admin.onboarding.business.general"),
              detail: t("admin.onboarding.business.generalDetail"),
            },
            {
              value: "PHARMACY",
              label: t("admin.onboarding.business.pharmacy"),
              detail: t("admin.onboarding.business.pharmacyDetail"),
            },
            {
              value: "GROCERY",
              label: t("admin.onboarding.business.grocery"),
              detail: t("admin.onboarding.business.groceryDetail"),
            },
          ]}
        />
        <FormTextField
          name="phone"
          label={t("admin.onboarding.phone")}
          type="tel"
          inputMode="tel"
          autoComplete="tel"
        />
        <FormTextField
          name="address"
          label={t("admin.onboarding.address")}
          autoComplete="street-address"
        />
        <FormError />
        <FormSubmit size="lg">{t("admin.onboarding.continue")}</FormSubmit>
      </Form>
    </>
  );
}

// ---- 2. VAT --------------------------------------------------------------------------------------

/** A Sri Lankan VAT number as the server takes it (BIZ-02): nine digits, a dash, four digits. */
const VAT_NUMBER = /^\d{9}-\d{4}$/;

export function TaxStep({ onDone }: StepProps) {
  const tenant = useTenant();
  if (!tenant.data) return <Loading />;
  return <TaxForm tenant={tenant.data} onDone={onDone} />;
}

function TaxForm({
  tenant,
  onDone,
}: StepProps & { tenant: ApiComponents["schemas"]["BusinessProfileView"] }) {
  const { t } = useTranslation();
  const queryClient = useQueryClient();
  const [registered, setRegistered] = useState<"YES" | "NO">(tenant.vatNumber ? "YES" : "NO");
  const form = useZodForm(
    z.object({
      vatNumber: z.string().trim(),
    }),
    { defaultValues: { vatNumber: tenant.vatNumber ?? "" } },
  );

  async function submit({ vatNumber }: { vatNumber: string }) {
    if (registered === "YES" && !VAT_NUMBER.test(vatNumber)) {
      form.setError(
        "vatNumber",
        { type: "client", message: t("admin.onboarding.tax.format") },
        { shouldFocus: true },
      );
      return;
    }
    const saved = await saveTenant(tenant, { vatNumber: registered === "YES" ? vatNumber : "" });
    if (saved) queryClient.setQueryData(keys.tenant, saved);
    await onDone("DONE");
  }

  return (
    <>
      <StepHeading title={t("admin.onboarding.tax.title")} />
      <Form form={form} onSubmit={submit}>
        <Choice<"YES" | "NO">
          label={t("admin.onboarding.tax.registered")}
          name="registered"
          value={registered}
          onChange={setRegistered}
          options={[
            { value: "YES", label: t("admin.onboarding.tax.yes") },
            { value: "NO", label: t("admin.onboarding.tax.no") },
          ]}
        />
        {registered === "YES" ? (
          <>
            <FormTextField
              name="vatNumber"
              label={t("admin.onboarding.tax.number")}
              placeholder="114128890-7000"
              inputMode="numeric"
              maxLength={14}
            />
            <Notice>{t("admin.onboarding.tax.rates")}</Notice>
          </>
        ) : (
          <Notice>{t("admin.onboarding.tax.none")}</Notice>
        )}
        <FormError />
        <FormSubmit size="lg">{t("admin.onboarding.continue")}</FormSubmit>
      </Form>
    </>
  );
}

// ---- 3. First branch -----------------------------------------------------------------------------

export function BranchStep({ onDone }: StepProps) {
  const branches = useBranches();
  const first = branches.data?.[0];
  if (!first) return <Loading />;
  return <BranchForm branch={first} onDone={onDone} />;
}

function BranchForm({ branch, onDone }: StepProps & { branch: Branch }) {
  const { t } = useTranslation();
  const queryClient = useQueryClient();
  const form = useZodForm(
    z.object({
      name: z.string().trim().min(1).max(200),
      address: z.string().trim().max(500),
      phone: z.string().trim().max(40),
    }),
    {
      defaultValues: {
        name: branch.name ?? "",
        address: branch.address ?? "",
        phone: branch.phone ?? "",
      },
    },
  );

  async function submit(values: { name: string; address: string; phone: string }) {
    await api.PUT("/api/v1/branches/{id}", {
      params: { path: { id: branch.id ?? "" }, header: { "If-Match": ifMatch(branch.version) } },
      body: values,
    });
    await queryClient.invalidateQueries({ queryKey: keys.branches });
    await onDone("DONE");
  }

  return (
    <>
      <StepHeading
        title={t("admin.onboarding.branch.title")}
        lead={t("admin.onboarding.branch.lead")}
      />
      <Form form={form} onSubmit={submit}>
        <FormTextField name="name" label={t("admin.signUp.branchName")} autoFocus />
        <div className="flex items-start gap-2 rounded-control bg-subtle px-4 py-3 text-sm text-fg-muted">
          <Lock size={16} aria-hidden className="mt-0.5 flex-none" />
          <span>
            {t("admin.onboarding.branch.code")} <b className="font-mono text-fg">{branch.code}</b>.{" "}
            {t("admin.onboarding.branch.codeFixed")}
          </span>
        </div>
        <FormTextField
          name="address"
          label={t("admin.onboarding.address")}
          autoComplete="street-address"
        />
        <FormTextField
          name="phone"
          label={t("admin.onboarding.phone")}
          type="tel"
          inputMode="tel"
        />
        <FormError />
        <FormSubmit size="lg">{t("admin.onboarding.continue")}</FormSubmit>
      </Form>
    </>
  );
}

// ---- 4. First register ---------------------------------------------------------------------------

type Register = ApiComponents["schemas"]["RegisterView"];
type EnrollmentCode = ApiComponents["schemas"]["EnrollmentCodeView"];

export function RegisterStep({ onDone }: StepProps) {
  const branches = useBranches();
  const branch = branches.data?.[0];
  const registers = useQuery({
    queryKey: keys.registers(branch?.id ?? ""),
    enabled: Boolean(branch?.id),
    queryFn: async () =>
      (
        await api.GET("/api/v1/branches/{id}/registers", {
          params: { path: { id: branch?.id ?? "" } },
        })
      ).data ?? [],
  });
  if (!branch || !registers.data) return <Loading />;
  return (
    <RegisterForm
      branch={branch}
      existing={registers.data.find((r) => r.active !== false)}
      onDone={onDone}
    />
  );
}

function RegisterForm({
  branch,
  existing,
  onDone,
}: StepProps & { branch: Branch; existing: Register | undefined }) {
  const { t, i18n } = useTranslation();
  const queryClient = useQueryClient();
  const [register, setRegister] = useState<Register | undefined>(existing);
  const [code, setCode] = useState<EnrollmentCode | null>(null);
  const form = useZodForm(
    z.object({
      code: z
        .string()
        .trim()
        .transform((value) => value.toUpperCase())
        .pipe(z.string().regex(/^[A-Z0-9]{2,12}$/, t("admin.signUp.codeRule"))),
      name: z.string().trim().max(100),
    }),
    { defaultValues: { code: "R01", name: "" } },
  );

  async function add(values: { code: string; name: string }) {
    const { data } = await api.POST("/api/v1/branches/{id}/registers", {
      params: { path: { id: branch.id ?? "" } },
      body: { code: values.code, ...(values.name ? { name: values.name } : {}) },
    });
    await queryClient.invalidateQueries({ queryKey: keys.registers(branch.id ?? "") });
    if (data) {
      setRegister(data);
      await newCode(data);
    }
  }

  async function newCode(of: Register) {
    const { data } = await api.POST("/api/v1/registers/{id}/enrollment-codes", {
      params: { path: { id: of.id ?? "" } },
    });
    setCode(data ?? null);
  }

  const lead = t("admin.onboarding.register.lead");
  if (!register) {
    return (
      <>
        <StepHeading title={t("admin.onboarding.register.title")} lead={lead} />
        <Form form={form} onSubmit={add}>
          <FormTextField
            name="code"
            label={t("admin.onboarding.register.code")}
            hint={t("admin.onboarding.register.codeHint", { branch: branch.code })}
            autoCapitalize="characters"
            maxLength={12}
            autoFocus
          />
          <FormTextField
            name="name"
            label={t("admin.onboarding.register.name")}
            placeholder={t("admin.onboarding.register.namePlaceholder")}
          />
          <FormError />
          <FormSubmit size="lg">{t("admin.onboarding.register.add")}</FormSubmit>
        </Form>
        <Button variant="ghost" size="sm" onClick={() => void onDone("SKIPPED")}>
          {t("admin.onboarding.skip")}
        </Button>
      </>
    );
  }
  const expires = code?.expiresAt
    ? new Date(code.expiresAt).toLocaleTimeString(i18n.language, {
        hour: "numeric",
        minute: "2-digit",
      })
    : "";
  return (
    <>
      <StepHeading
        title={t("admin.onboarding.register.title")}
        lead={t("admin.onboarding.register.added", { register: `${branch.code}-${register.code}` })}
      />
      {code?.code ? (
        <div className="flex flex-col items-center gap-2 rounded-control bg-subtle p-5 text-center">
          <span className="text-[13px] font-medium text-fg-muted">
            {t("admin.onboarding.register.enrollmentCode")}
          </span>
          <b className="font-mono text-2xl tracking-wider text-fg" aria-live="polite">
            {code.code}
          </b>
          <span className="text-sm text-fg-muted">
            {t("admin.onboarding.register.typeIt", { time: expires })}
          </span>
        </div>
      ) : (
        <Button variant="secondary" onClick={() => void newCode(register)}>
          {t("admin.onboarding.register.makeCode")}
        </Button>
      )}
      {code?.code && (
        <Button variant="ghost" size="sm" onClick={() => void newCode(register)}>
          {t("admin.onboarding.register.newCode")}
        </Button>
      )}
      <Button variant="primary" size="lg" onClick={() => void onDone("DONE")}>
        {t("admin.onboarding.continue")}
      </Button>
    </>
  );
}

// ---- 5. Products --------------------------------------------------------------------------------

export function ProductsStep({ onDone }: StepProps) {
  const { t } = useTranslation();
  return (
    <>
      <StepHeading
        title={t("admin.onboarding.products.title")}
        lead={t("admin.onboarding.products.lead")}
      />
      <Notice>{t("admin.onboarding.products.later")}</Notice>
      <Button variant="primary" size="lg" onClick={() => void onDone("SKIPPED")}>
        {t("admin.onboarding.continue")}
      </Button>
    </>
  );
}

// ---- 6. Staff -----------------------------------------------------------------------------------

export function StaffStep({ onDone }: StepProps) {
  const roles = useQuery({
    queryKey: keys.roles,
    queryFn: async () => (await api.GET("/api/v1/roles")).data ?? [],
  });
  if (!roles.data) return <Loading />;
  return <StaffForm roles={roles.data} onDone={onDone} />;
}

function StaffForm({
  roles,
  onDone,
}: StepProps & { roles: ApiComponents["schemas"]["RoleView"][] }) {
  const { t, i18n } = useTranslation();
  // The owner is already there; invite someone for another role, a manager first if there is one.
  const choices = roles.filter((role) => role.name !== "Owner");
  const [roleId, setRoleId] = useState(
    (choices.find((role) => role.name === "Manager") ?? choices[0])?.id ?? "",
  );
  const [language, setLanguage] = useState(i18n.language);
  const form = useZodForm(
    z.object({
      fullName: z.string().trim().min(1).max(200),
      email: z.string().trim().pipe(z.email()),
    }),
    {
      defaultValues: { fullName: "", email: "" },
      // Checked on Send: leaving the empty name for "Skip for now" would otherwise show Required,
      // and the line it adds moves the button away from the click.
      mode: "onSubmit",
    },
  );

  async function submit(values: { fullName: string; email: string }) {
    await api.POST("/api/v1/users", {
      body: { ...values, language, roles: [{ roleId }] },
    });
    await onDone("DONE");
  }

  return (
    <>
      <StepHeading
        title={t("admin.onboarding.staff.title")}
        lead={t("admin.onboarding.staff.lead")}
      />
      <Form form={form} onSubmit={submit}>
        <FormTextField name="fullName" label={t("admin.onboarding.staff.name")} autoFocus />
        <FormTextField
          name="email"
          label={t("admin.signIn.email")}
          type="email"
          inputMode="email"
        />
        <SelectField label={t("admin.onboarding.staff.role")} value={roleId} onChange={setRoleId}>
          {choices.map((role) => (
            <option key={role.id} value={role.id}>
              {role.name}
            </option>
          ))}
        </SelectField>
        <SelectField
          label={t("admin.onboarding.staff.language")}
          value={language}
          onChange={setLanguage}
        >
          {LANGUAGES.map(({ code, name }) => (
            <option key={code} value={code} lang={code}>
              {name}
            </option>
          ))}
        </SelectField>
        <FormError />
        <FormSubmit size="lg">{t("admin.onboarding.staff.invite")}</FormSubmit>
      </Form>
      <Button variant="ghost" size="sm" onClick={() => void onDone("SKIPPED")}>
        {t("admin.onboarding.skip")}
      </Button>
    </>
  );
}
