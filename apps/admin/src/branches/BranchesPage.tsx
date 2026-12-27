// A-81 Branches & registers (ADMA-06, ../Doc/ui-screens.html; prototype #branches): the shop's
// branches with their details, each branch's registers, and the one-time code that enrolls a new
// device on a register (R-01). Changing a branch needs tenant.settings in every branch; adding and
// changing registers, and their codes, need device.manage in that branch. The server checks both.
import { useTranslation } from "@retailos/i18n";
import {
  Button,
  cx,
  Dialog,
  DialogClose,
  DialogContent,
  DialogFooter,
  errorReference,
  Form,
  FormError,
  FormSubmit,
  FormTextField,
  useToast,
  useZodForm,
} from "@retailos/ui";
import { useQueryClient } from "@tanstack/react-query";
import { Lock, Monitor, Plus } from "lucide-react";
import { useState, type ReactNode } from "react";
import { z } from "zod";
import { QrCode } from "../auth/QrCode";
import { usePlan, planKey } from "../business/api";
import { keys, useBranches, type Branch } from "../onboarding/api";
import { problemText } from "../problems";
import { useSession } from "../session";
import {
  addBranch,
  addRegister,
  changeRegister,
  CODE,
  makeEnrollmentCode,
  nextRegisterCode,
  saveBranch,
  useRegisters,
  type EnrollmentCode,
  type Register,
} from "./api";

export function BranchesPage() {
  const { t } = useTranslation();
  const branches = useBranches();
  const [chosen, setChosen] = useState<string | undefined>();
  if (!branches.data) {
    return (
      <p className="text-sm text-fg-muted">
        {t(branches.isError ? "form.unexpected" : "admin.signIn.loading")}
      </p>
    );
  }
  const list = branches.data;
  const branch = list.find((b) => b.id === chosen) ?? list[0];
  return (
    <div className="grid gap-4 lg:grid-cols-[minmax(0,360px)_minmax(0,1fr)] lg:items-start">
      <BranchList branches={list} chosen={branch} onChoose={setChosen} />
      {branch ? (
        <div className="flex flex-col gap-4">
          <BranchCard key={`${branch.id}-${branch.version}`} branch={branch} />
          <RegistersCard key={branch.id} branch={branch} />
        </div>
      ) : (
        <Card title={t("admin.branches.title")}>
          <Note>{t("admin.branches.none")}</Note>
        </Card>
      )}
    </div>
  );
}

function Card({
  title,
  action,
  children,
}: {
  title: string;
  action?: ReactNode;
  children: ReactNode;
}) {
  const id = `card-${title.replace(/\W+/g, "-").toLowerCase()}`;
  return (
    <section
      aria-labelledby={id}
      className="flex flex-col gap-4 rounded-card border border-divider bg-surface p-5 shadow-card md:p-6"
    >
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h2 id={id} className="text-base font-semibold text-fg">
          {title}
        </h2>
        {action}
      </div>
      {children}
    </section>
  );
}

function Note({ children }: { children: ReactNode }) {
  return <p className="text-sm text-fg-muted">{children}</p>;
}

/** An action's refusal, with the request id to quote to support (OBS-02). */
function Problem({ error }: { error: { text: string; reference?: string } | null }) {
  const { t } = useTranslation();
  if (!error) return null;
  return (
    <p role="alert" className="text-sm font-semibold text-error-text">
      {error.text}
      {error.reference && (
        <span className="block text-xs font-normal text-fg-muted">
          {t("form.reference", { id: error.reference })}
        </span>
      )}
    </p>
  );
}

function useProblem() {
  const { t } = useTranslation();
  const [error, setError] = useState<{ text: string; reference?: string } | null>(null);
  const show = (failure: unknown) => {
    const reference = errorReference(failure);
    setError({
      text: problemText(failure) ?? t("form.unexpected"),
      ...(reference ? { reference } : {}),
    });
  };
  return [error, show, () => setError(null)] as const;
}

/** Codes are capitals; people type them in any case. */
const codeField = (message: string) =>
  z
    .string()
    .trim()
    .transform((value) => value.toUpperCase())
    .pipe(z.string().regex(CODE, message));

// ---- The list of branches --------------------------------------------------------------------------

function BranchList({
  branches,
  chosen,
  onChoose,
}: {
  branches: Branch[];
  chosen: Branch | undefined;
  onChoose: (id: string | undefined) => void;
}) {
  const { t } = useTranslation();
  const mayAdd = useSession().can({ anyOf: ["tenant.settings"], where: "all" });
  return (
    <Card
      title={t("admin.branches.title")}
      action={mayAdd && <AddBranchButton onAdded={(branch) => onChoose(branch.id)} />}
    >
      <ul className="flex flex-col gap-2">
        {branches.map((branch) => (
          <li key={branch.id}>
            <button
              type="button"
              aria-pressed={branch.id === chosen?.id}
              onClick={() => onChoose(branch.id)}
              className={cx(
                "flex w-full flex-col items-start gap-0.5 rounded-control border px-4 py-3 text-left text-sm",
                branch.id === chosen?.id
                  ? "border-primary bg-primary-tint"
                  : "border-border hover:bg-hover",
              )}
            >
              <b className="font-semibold text-fg">
                <span className="font-mono">{branch.code}</span> · {branch.name}
              </b>
              <RegisterCount branch={branch} />
            </button>
          </li>
        ))}
      </ul>
      <PlanRoom />
    </Card>
  );
}

function RegisterCount({ branch }: { branch: Branch }) {
  const { t } = useTranslation();
  const registers = useRegisters(branch.id);
  if (!registers.data) return null;
  const count = registers.data.filter((r) => r.active !== false).length;
  return <span className="text-fg-muted">{t("admin.branches.registerCount", { count })}</span>;
}

/** What the plan allows (BIZ-06), so a refusal (PLAN-001) comes as no surprise. */
function PlanRoom() {
  const { t } = useTranslation();
  const plan = usePlan();
  if (!plan.data) return null;
  const branches = plan.data.limits?.branches;
  const perBranch = plan.data.registersPerBranch;
  const name = plan.data.plan
    ? plan.data.plan.charAt(0) + plan.data.plan.slice(1).toLowerCase()
    : "";
  const parts = [
    branches?.allowed === undefined
      ? t("admin.branches.planBranchesUnlimited")
      : t("admin.branches.planBranches", { used: branches.used ?? 0, allowed: branches.allowed }),
    perBranch === undefined
      ? t("admin.branches.planRegistersUnlimited")
      : t("admin.branches.planRegisters", { count: perBranch }),
  ];
  return <Note>{t("admin.branches.plan", { plan: name, room: parts.join(" · ") })}</Note>;
}

function AddBranchButton({ onAdded }: { onAdded: (branch: Branch) => void }) {
  const { t } = useTranslation();
  const toast = useToast();
  const queryClient = useQueryClient();
  const [open, setOpen] = useState(false);
  const form = useZodForm(
    z.object({
      code: codeField(t("admin.signUp.codeRule")),
      name: z.string().trim().min(1).max(100),
      address: z.string().trim().max(300),
      phone: z.string().trim().max(30),
    }),
    { defaultValues: { code: "", name: "", address: "", phone: "" } },
  );

  async function submit(values: { code: string; name: string; address: string; phone: string }) {
    const added = await addBranch(values);
    await queryClient.invalidateQueries({ queryKey: keys.branches, exact: true });
    await queryClient.invalidateQueries({ queryKey: planKey });
    setOpen(false);
    form.reset();
    if (added) {
      onAdded(added);
      toast({ title: t("admin.branches.branchAdded", { code: added.code }) });
    }
  }

  return (
    <Dialog
      open={open}
      onOpenChange={(next) => {
        setOpen(next);
        if (!next) form.reset();
      }}
    >
      <Button variant="secondary" size="sm" onClick={() => setOpen(true)}>
        <Plus size={16} aria-hidden />
        {t("admin.branches.addBranch")}
      </Button>
      <DialogContent title={t("admin.branches.addBranch")}>
        <Form form={form} onSubmit={submit}>
          <div className="grid gap-4 sm:grid-cols-2">
            <FormTextField
              name="code"
              label={t("admin.branches.code")}
              hint={t("admin.branches.codeHint")}
              placeholder="NEG01"
              autoCapitalize="characters"
              maxLength={12}
              autoFocus
            />
            <FormTextField name="name" label={t("admin.branches.name")} placeholder="Negombo" />
          </div>
          <FormTextField
            name="address"
            label={t("admin.business.address")}
            autoComplete="street-address"
          />
          <FormTextField
            name="phone"
            label={t("admin.business.phone")}
            type="tel"
            inputMode="tel"
          />
          <FormError />
          <DialogFooter>
            <DialogClose asChild>
              <Button variant="secondary">{t("admin.branches.cancel")}</Button>
            </DialogClose>
            <FormSubmit>{t("admin.branches.addBranch")}</FormSubmit>
          </DialogFooter>
        </Form>
      </DialogContent>
    </Dialog>
  );
}

// ---- One branch ------------------------------------------------------------------------------------

function BranchCard({ branch }: { branch: Branch }) {
  const { t } = useTranslation();
  const mayChange = useSession().can({ anyOf: ["tenant.settings"], where: "all" });
  const title = `${branch.code} · ${branch.name}`;
  if (!mayChange) {
    return (
      <Card title={title}>
        <dl className="grid grid-cols-[auto_1fr] gap-x-6 gap-y-2 text-sm">
          <dt className="text-fg-muted">{t("admin.branches.code")}</dt>
          <dd className="font-mono text-fg">{branch.code}</dd>
          <dt className="text-fg-muted">{t("admin.business.address")}</dt>
          <dd className="text-fg">{branch.address || "—"}</dd>
          <dt className="text-fg-muted">{t("admin.business.phone")}</dt>
          <dd className="text-fg">{branch.phone || "—"}</dd>
        </dl>
        <Note>{t("admin.branches.ownerChanges")}</Note>
      </Card>
    );
  }
  return (
    <Card title={title}>
      <BranchForm branch={branch} />
    </Card>
  );
}

function BranchForm({ branch }: { branch: Branch }) {
  const { t } = useTranslation();
  const toast = useToast();
  const queryClient = useQueryClient();
  const form = useZodForm(
    z.object({
      name: z.string().trim().min(1).max(100),
      address: z.string().trim().max(300),
      phone: z.string().trim().max(30),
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
    const saved = await saveBranch(branch, values);
    toast({ title: t("admin.branches.branchSaved") });
    if (saved) {
      queryClient.setQueryData<Branch[]>(keys.branches, (list) =>
        list?.map((b) => (b.id === saved.id ? saved : b)),
      );
    }
  }

  return (
    <Form form={form} onSubmit={submit}>
      <div className="flex items-start gap-2 rounded-control bg-subtle px-4 py-3 text-sm text-fg-muted">
        <Lock size={16} aria-hidden className="mt-0.5 flex-none" />
        <span>
          {t("admin.onboarding.branch.code")} <b className="font-mono text-fg">{branch.code}</b>.{" "}
          {t("admin.onboarding.branch.codeFixed")}
        </span>
      </div>
      <FormTextField name="name" label={t("admin.branches.name")} />
      <FormTextField
        name="address"
        label={t("admin.business.address")}
        autoComplete="street-address"
      />
      <FormTextField name="phone" label={t("admin.business.phone")} type="tel" inputMode="tel" />
      <FormError />
      <div className="flex justify-end gap-2">
        <Button variant="secondary" disabled={!form.formState.isDirty} onClick={() => form.reset()}>
          {t("admin.business.discard")}
        </Button>
        <FormSubmit disabled={!form.formState.isDirty}>{t("admin.branches.saveBranch")}</FormSubmit>
      </div>
    </Form>
  );
}

// ---- Its registers ---------------------------------------------------------------------------------

function RegistersCard({ branch }: { branch: Branch }) {
  const { t } = useTranslation();
  const registers = useRegisters(branch.id);
  const mayManage = useSession().can({
    anyOf: ["device.manage"],
    where: { branchId: branch.id ?? "" },
  });
  const [enrolling, setEnrolling] = useState<{
    register: Register;
    code: EnrollmentCode;
  } | null>(null);
  const [error, showError, clearError] = useProblem();

  async function enroll(register: Register) {
    clearError();
    try {
      const code = await makeEnrollmentCode(register);
      if (code) setEnrolling({ register, code });
    } catch (failure) {
      showError(failure);
    }
  }

  const list = registers.data ?? [];
  return (
    <Card
      title={t("admin.branches.registers")}
      action={
        mayManage && (
          <AddRegisterButton
            branch={branch}
            registers={list}
            onAdded={(register) => void enroll(register)}
          />
        )
      }
    >
      {!registers.data ? (
        <Note>{t(registers.isError ? "form.unexpected" : "admin.signIn.loading")}</Note>
      ) : list.length === 0 ? (
        <Note>{t("admin.branches.noRegisters")}</Note>
      ) : (
        <ul className="flex flex-col divide-y divide-divider">
          {list.map((register) => (
            <RegisterRow
              key={register.id}
              branch={branch}
              register={register}
              mayManage={mayManage}
              onEnroll={() => void enroll(register)}
              onError={showError}
            />
          ))}
        </ul>
      )}
      <Problem error={error} />
      <Note>{t("admin.branches.devicesLater")}</Note>
      {enrolling && (
        <EnrollmentDialog
          name={`${branch.code}-${enrolling.register.code}`}
          code={enrolling.code}
          onNewCode={() => void enroll(enrolling.register)}
          onClose={() => setEnrolling(null)}
        />
      )}
    </Card>
  );
}

function RegisterRow({
  branch,
  register,
  mayManage,
  onEnroll,
  onError,
}: {
  branch: Branch;
  register: Register;
  mayManage: boolean;
  onEnroll: () => void;
  onError: (failure: unknown) => void;
}) {
  const { t } = useTranslation();
  const queryClient = useQueryClient();
  const active = register.active !== false;
  const name = `${branch.code}-${register.code}`;

  async function change(to: { name?: string; active?: boolean }) {
    try {
      await changeRegister(register, to);
    } catch (failure) {
      onError(failure);
    } finally {
      await queryClient.invalidateQueries({ queryKey: keys.registers(branch.id ?? "") });
      await queryClient.invalidateQueries({ queryKey: planKey });
    }
  }

  return (
    <li className="flex flex-wrap items-center gap-3 py-3 first:pt-0 last:pb-0">
      <span
        className={cx(
          "grid size-10 flex-none place-items-center rounded-control",
          active ? "bg-primary-tint text-primary-text" : "bg-subtle text-fg-muted",
        )}
      >
        <Monitor size={18} aria-hidden />
      </span>
      <span className="flex min-w-0 flex-1 flex-col">
        <b className="font-mono text-sm font-semibold text-fg">{name}</b>
        {register.name && <span className="text-sm text-fg-muted">{register.name}</span>}
      </span>
      <span
        className={cx(
          "rounded-full px-2.5 py-1 text-xs font-semibold",
          active ? "bg-success-tint text-success-text" : "bg-subtle text-fg-muted",
        )}
      >
        {t(active ? "admin.branches.active" : "admin.branches.off")}
      </span>
      {mayManage && (
        <span className="flex flex-wrap gap-1">
          {active ? (
            <>
              <Button variant="ghost" size="sm" onClick={onEnroll}>
                {t("admin.branches.enrollmentCode")}
              </Button>
              <RenameButton register={register} name={name} onRename={(n) => change({ name: n })} />
              <TurnOffButton name={name} onConfirm={() => change({ active: false })} />
            </>
          ) : (
            <Button variant="ghost" size="sm" onClick={() => void change({ active: true })}>
              {t("admin.branches.turnOn")}
            </Button>
          )}
        </span>
      )}
    </li>
  );
}

function AddRegisterButton({
  branch,
  registers,
  onAdded,
}: {
  branch: Branch;
  registers: Register[];
  onAdded: (register: Register) => void;
}) {
  const { t } = useTranslation();
  const queryClient = useQueryClient();
  const [open, setOpen] = useState(false);
  const form = useZodForm(
    z.object({
      code: codeField(t("admin.signUp.codeRule")),
      name: z.string().trim().max(60),
    }),
    { defaultValues: { code: "", name: "" } },
  );

  async function submit(values: { code: string; name: string }) {
    const added = await addRegister(branch.id ?? "", values);
    await queryClient.invalidateQueries({ queryKey: keys.registers(branch.id ?? "") });
    await queryClient.invalidateQueries({ queryKey: planKey });
    setOpen(false);
    if (added) onAdded(added);
  }

  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <Button
        variant="primary"
        size="sm"
        onClick={() => {
          form.reset({ code: nextRegisterCode(registers), name: "" });
          setOpen(true);
        }}
      >
        <Plus size={16} aria-hidden />
        {t("admin.branches.addRegister")}
      </Button>
      <DialogContent
        title={t("admin.branches.addRegister")}
        description={`${branch.code} · ${branch.name}`}
      >
        <Form form={form} onSubmit={submit}>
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
            maxLength={60}
          />
          <FormError />
          <DialogFooter>
            <DialogClose asChild>
              <Button variant="secondary">{t("admin.branches.cancel")}</Button>
            </DialogClose>
            <FormSubmit>{t("admin.branches.addRegister")}</FormSubmit>
          </DialogFooter>
        </Form>
      </DialogContent>
    </Dialog>
  );
}

function RenameButton({
  register,
  name,
  onRename,
}: {
  register: Register;
  name: string;
  onRename: (name: string) => Promise<void>;
}) {
  const { t } = useTranslation();
  const [open, setOpen] = useState(false);
  const form = useZodForm(z.object({ name: z.string().trim().max(60) }), {
    defaultValues: { name: register.name ?? "" },
  });

  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <Button
        variant="ghost"
        size="sm"
        onClick={() => {
          form.reset({ name: register.name ?? "" });
          setOpen(true);
        }}
        aria-label={t("admin.branches.renameOne", { register: name })}
      >
        {t("admin.branches.rename")}
      </Button>
      <DialogContent title={t("admin.branches.renameOne", { register: name })}>
        <Form
          form={form}
          onSubmit={async ({ name: newName }) => {
            await onRename(newName);
            setOpen(false);
          }}
        >
          <FormTextField
            name="name"
            label={t("admin.onboarding.register.name")}
            placeholder={t("admin.onboarding.register.namePlaceholder")}
            maxLength={60}
            autoFocus
          />
          <FormError />
          <DialogFooter>
            <DialogClose asChild>
              <Button variant="secondary">{t("admin.branches.cancel")}</Button>
            </DialogClose>
            <FormSubmit>{t("admin.branches.save")}</FormSubmit>
          </DialogFooter>
        </Form>
      </DialogContent>
    </Dialog>
  );
}

/** Turning a register off is confirmed (U1 in ../Doc/ui-design.html): it stops it selling. */
function TurnOffButton({ name, onConfirm }: { name: string; onConfirm: () => Promise<void> }) {
  const { t } = useTranslation();
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <Button
        variant="ghost"
        size="sm"
        onClick={() => setOpen(true)}
        aria-label={t("admin.branches.turnOffOne", { register: name })}
      >
        {t("admin.branches.turnOff")}
      </Button>
      <DialogContent
        title={t("admin.branches.turnOffAsk", { register: name })}
        description={t("admin.branches.turnOffLead")}
      >
        <DialogFooter>
          <DialogClose asChild>
            <Button variant="secondary">{t("admin.branches.cancel")}</Button>
          </DialogClose>
          <Button
            variant="danger"
            disabled={busy}
            onClick={() => {
              setBusy(true);
              void onConfirm().finally(() => {
                setBusy(false);
                setOpen(false);
              });
            }}
          >
            {t("admin.branches.turnOff")}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}

/** The one-time code, shown once: typed or scanned on the new register (R-01). */
function EnrollmentDialog({
  name,
  code,
  onNewCode,
  onClose,
}: {
  name: string;
  code: EnrollmentCode;
  onNewCode: () => void;
  onClose: () => void;
}) {
  const { t, i18n } = useTranslation();
  const until = code.expiresAt
    ? new Date(code.expiresAt).toLocaleTimeString(i18n.language, {
        hour: "numeric",
        minute: "2-digit",
      })
    : "";
  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent title={t("admin.branches.enrollTitle")} description={name}>
        <div className="flex flex-col items-center gap-3 rounded-control bg-subtle p-5 text-center">
          <QrCode text={code.code ?? ""} label={t("admin.branches.qrLabel")} size={176} />
          <b className="font-mono text-2xl tracking-wider text-fg" aria-live="polite">
            {code.code}
          </b>
          <span className="text-sm text-fg-muted">
            {t("admin.branches.validUntil", { time: until })}
          </span>
        </div>
        <ol className="flex list-decimal flex-col gap-1.5 pl-5 text-sm text-fg">
          <li>{t("admin.branches.enrollStep1")}</li>
          <li>{t("admin.branches.enrollStep2")}</li>
          <li>{t("admin.branches.enrollStep3")}</li>
        </ol>
        <DialogFooter>
          <Button variant="ghost" onClick={onNewCode}>
            {t("admin.onboarding.register.newCode")}
          </Button>
          <DialogClose asChild>
            <Button variant="primary">{t("admin.branches.done")}</Button>
          </DialogClose>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
