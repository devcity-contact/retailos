// A-90 My profile (ADMA-11, ../Doc/ui-screens.html; prototype #profile): the signed-in person's own
// account. Their language, kept with the account; their password, which ends every other sign-in;
// two-step sign-in; and the browsers they are signed in on, any of which they can sign out. For
// everyone signed in: it is always their own.
import { ApiError } from "@retailos/api-client";
import { LANGUAGES, setLanguage, useTranslation } from "@retailos/i18n";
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
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { Download, LogOut, Monitor, Smartphone } from "lucide-react";
import { useState } from "react";
import { z } from "zod";
import { api } from "../auth/api";
import { NewPasswordFields, newPassword, typedTwice } from "../auth/parts";
import { QrCode } from "../auth/QrCode";
import { i18n } from "../i18n";
import { useSession } from "../session";
import { Card, Note, Problem, useProblem } from "../shell/page";
import {
  browserOf,
  changePassword,
  endSignIn,
  meKey,
  sessionsKey,
  useMe,
  useSignIns,
  type Me,
  type SignIn,
} from "./api";

/** The code the authenticator app shows was wrong (TwoStepService). */
const WRONG_CODE = "AUTH-005";

export function AccountPage() {
  const { t } = useTranslation();
  const me = useMe();
  if (!me.data) {
    return (
      <p className="text-sm text-fg-muted">
        {t(me.isError ? "form.unexpected" : "admin.signIn.loading")}
      </p>
    );
  }
  return (
    <div className="grid gap-4 lg:grid-cols-[minmax(0,1fr)_minmax(0,1fr)] lg:items-start">
      <div className="flex flex-col gap-4">
        <YouCard me={me.data} />
        <LanguageCard />
        <PasswordCard />
      </div>
      <div className="flex flex-col gap-4">
        <TwoStepCard me={me.data} />
        <SignInsCard />
      </div>
    </div>
  );
}

// ---- You -----------------------------------------------------------------------------------------

function YouCard({ me }: { me: Me }) {
  const { t } = useTranslation();
  const session = useSession();
  const roles = [...new Set((me.roles ?? []).map((role) => role.name))].join(", ");
  return (
    <Card
      title={me.fullName ?? ""}
      action={
        <Button variant="secondary" size="sm" onClick={session.signOut}>
          <LogOut size={16} aria-hidden />
          {t("admin.shell.signOut")}
        </Button>
      }
    >
      <dl className="grid grid-cols-[auto_1fr] gap-x-6 gap-y-2 text-sm">
        <dt className="text-fg-muted">{t("admin.signIn.email")}</dt>
        <dd className="break-all text-fg">{me.email}</dd>
        {roles && (
          <>
            <dt className="text-fg-muted">{t("admin.staff.rolesHeld")}</dt>
            <dd className="text-fg">{roles}</dd>
          </>
        )}
      </dl>
    </Card>
  );
}

// ---- Language ------------------------------------------------------------------------------------

function LanguageCard() {
  const { t, i18n: current } = useTranslation();
  const queryClient = useQueryClient();
  const [error, showError, clearError] = useProblem();

  async function choose(code: (typeof LANGUAGES)[number]["code"]) {
    clearError();
    await setLanguage(i18n, code);
    try {
      await api.PUT("/api/v1/me/language", { body: { language: code } });
      await queryClient.invalidateQueries({ queryKey: meKey });
    } catch (failure) {
      showError(failure);
    }
  }

  return (
    <Card title={t("admin.account.language")}>
      <div role="group" aria-label={t("admin.account.language")} className="flex flex-wrap gap-2">
        {LANGUAGES.map(({ code, name }) => (
          <button
            key={code}
            type="button"
            lang={code}
            aria-pressed={current.language === code}
            onClick={() => void choose(code)}
            className={cx(
              "h-11 rounded-control border px-4 text-[15px] font-semibold",
              current.language === code
                ? "border-primary bg-primary-tint text-primary-text"
                : "border-border text-fg hover:bg-hover",
            )}
          >
            {name}
          </button>
        ))}
      </div>
      <Note>{t("admin.account.languageNote")}</Note>
      <Problem error={error} />
    </Card>
  );
}

// ---- Password ------------------------------------------------------------------------------------

function PasswordCard() {
  const { t } = useTranslation();
  const toast = useToast();
  const queryClient = useQueryClient();
  const form = useZodForm(
    z
      .object({
        currentPassword: z.string().min(1),
        newPassword: newPassword(),
        repeat: z.string(),
      })
      .refine((v) => v.newPassword === v.repeat, typedTwice(t("admin.password.mismatch"))),
    { defaultValues: { currentPassword: "", newPassword: "", repeat: "" } },
  );

  async function submit(values: { currentPassword: string; newPassword: string }) {
    await changePassword(values.currentPassword, values.newPassword);
    form.reset();
    toast({ title: t("admin.account.passwordChanged") });
    await queryClient.invalidateQueries({ queryKey: sessionsKey });
  }

  return (
    <Card title={t("admin.account.password")}>
      <Form form={form} onSubmit={submit}>
        <FormTextField
          name="currentPassword"
          label={t("admin.account.currentPassword")}
          type="password"
          autoComplete="current-password"
        />
        <NewPasswordFields name="newPassword" label={t("admin.password.new")} focus={false} />
        <Note>{t("admin.account.passwordNote")}</Note>
        <FormError />
        <FormSubmit className="self-start">{t("admin.account.changePassword")}</FormSubmit>
      </Form>
    </Card>
  );
}

// ---- Two-step sign-in ----------------------------------------------------------------------------

function TwoStepCard({ me }: { me: Me }) {
  const { t } = useTranslation();
  const [settingUp, setSettingUp] = useState(false);
  const on = me.twoStepEnabled === true;
  return (
    <Card
      title={t("admin.account.twoStep")}
      action={
        <span
          className={cx(
            "rounded-full px-2.5 py-1 text-xs font-semibold",
            on ? "bg-success-tint text-success-text" : "bg-subtle text-fg-muted",
          )}
        >
          {t(on ? "admin.account.on" : "admin.account.off")}
        </span>
      }
    >
      <Note>
        {t(
          on
            ? me.twoStepRequired
              ? "admin.account.twoStepRequired"
              : "admin.account.twoStepOn"
            : "admin.account.twoStepOff",
        )}
      </Note>
      {!on &&
        (settingUp ? (
          <TwoStepSetup email={me.email ?? ""} onDone={() => setSettingUp(false)} />
        ) : (
          <Button variant="primary" className="self-start" onClick={() => setSettingUp(true)}>
            {t("admin.account.setUp")}
          </Button>
        ))}
    </Card>
  );
}

/** The authenticator app's secret, one code from it, then the recovery codes, shown once. */
function TwoStepSetup({ email, onDone }: { email: string; onDone: () => void }) {
  const { t } = useTranslation();
  const queryClient = useQueryClient();
  const toast = useToast();
  const [codes, setCodes] = useState<string[] | null>(null);
  const [saved, setSaved] = useState(false);
  // One secret per visit: never fetched again while the person is scanning it.
  const secret = useQuery({
    queryKey: ["two-step-setup", "account"],
    queryFn: async () => {
      const { data } = await api.POST("/api/v1/auth/mfa/setup");
      if (!data?.otpauthUri || !data.secret) throw new Error("Setup answered without a secret");
      return { uri: data.otpauthUri, key: data.secret };
    },
    staleTime: Infinity,
    gcTime: 0,
    retry: false,
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
  });
  const form = useZodForm(
    z.object({
      code: z
        .string()
        .transform((code) => code.replace(/\s/g, ""))
        .pipe(z.string().regex(/^\d{6}$/, t("admin.signIn.sixDigits"))),
    }),
    { defaultValues: { code: "" } },
  );

  async function confirm({ code }: { code: string }) {
    try {
      const { data } = await api.POST("/api/v1/auth/mfa/confirm", { body: { code } });
      if (!data?.recoveryCodes) throw new Error("Confirm answered without recovery codes");
      setCodes(data.recoveryCodes);
    } catch (error) {
      if (error instanceof ApiError && error.problem.code === WRONG_CODE) {
        form.setError(
          "code",
          { type: "server", message: t("admin.signIn.wrongCode") },
          { shouldFocus: true },
        );
        return;
      }
      throw error;
    }
  }

  async function finish() {
    toast({ title: t("admin.account.twoStepTurnedOn") });
    await queryClient.invalidateQueries({ queryKey: meKey });
    onDone();
  }

  if (codes) {
    const download = () => {
      const file = new Blob([`RetailOS recovery codes for ${email}\n\n${codes.join("\n")}\n`], {
        type: "text/plain",
      });
      const link = document.createElement("a");
      link.href = URL.createObjectURL(file);
      link.download = "retailos-recovery-codes.txt";
      link.click();
      URL.revokeObjectURL(link.href);
    };
    return (
      <div className="flex flex-col gap-3">
        <Note>{t("admin.signIn.codesLead")}</Note>
        <ul
          aria-label={t("admin.signIn.codesTitle")}
          className="grid grid-cols-2 gap-2 rounded-control bg-subtle p-4 font-mono text-[15px] text-fg"
        >
          {codes.map((code) => (
            <li key={code}>{code}</li>
          ))}
        </ul>
        <Button variant="secondary" className="self-start" onClick={download}>
          <Download size={18} aria-hidden />
          {t("admin.signIn.download")}
        </Button>
        <label className="flex items-center gap-3 text-sm font-medium text-fg">
          <input
            type="checkbox"
            checked={saved}
            onChange={(event) => setSaved(event.target.checked)}
            className="size-5 accent-primary"
          />
          {t("admin.signIn.saved")}
        </label>
        <Button
          variant="primary"
          className="self-start"
          disabled={!saved}
          onClick={() => void finish()}
        >
          {t("admin.account.done")}
        </Button>
      </div>
    );
  }

  return (
    <div className="flex flex-col gap-4">
      <Note>{t("admin.signIn.setupLead")}</Note>
      {secret.data ? (
        <div className="flex flex-col items-center gap-4 sm:flex-row sm:items-center">
          <QrCode text={secret.data.uri} label={t("admin.signIn.qrLabel")} size={160} />
          <div className="flex min-w-0 flex-col gap-1 text-sm">
            <span className="text-fg-muted">{t("admin.signIn.setupKey")}</span>
            <b className="font-mono text-[15px] break-all text-fg">
              {secret.data.key.replace(/(.{4})/g, "$1 ").trim()}
            </b>
          </div>
        </div>
      ) : secret.isError ? (
        <p role="alert" className="text-sm font-semibold text-error-text">
          {t("admin.signIn.setupFailed")}
        </p>
      ) : (
        <Note>{t("admin.signIn.loading")}</Note>
      )}
      <Form form={form} onSubmit={confirm}>
        <FormTextField
          name="code"
          label={t("admin.signIn.setupCode")}
          autoComplete="one-time-code"
          inputMode="numeric"
          maxLength={7}
          disabled={!secret.data}
        />
        <FormError />
        <div className="flex gap-2">
          <FormSubmit disabled={!secret.data}>{t("admin.signIn.setupVerify")}</FormSubmit>
          <Button variant="ghost" onClick={onDone}>
            {t("admin.branches.cancel")}
          </Button>
        </div>
      </Form>
    </div>
  );
}

// ---- Where you're signed in ----------------------------------------------------------------------

function SignInsCard() {
  const { t } = useTranslation();
  const toast = useToast();
  const queryClient = useQueryClient();
  const signIns = useSignIns();
  const [error, showError, clearError] = useProblem();
  const [busy, setBusy] = useState(false);
  const list = signIns.data ?? [];
  const others = list.filter((s) => !s.current);

  async function end(ids: string[]) {
    clearError();
    setBusy(true);
    try {
      for (const id of ids) await endSignIn(id);
      toast({ title: t("admin.account.signedOutThere", { count: ids.length }) });
    } catch (failure) {
      showError(failure);
    } finally {
      setBusy(false);
      await queryClient.invalidateQueries({ queryKey: sessionsKey });
    }
  }

  return (
    <Card
      title={t("admin.account.signIns")}
      action={
        others.length > 1 && (
          <Button
            variant="ghost"
            size="sm"
            disabled={busy}
            onClick={() => void end(others.map((s) => s.id ?? ""))}
          >
            {t("admin.account.signOutOthers")}
          </Button>
        )
      }
    >
      {!signIns.data ? (
        <Note>{t(signIns.isError ? "form.unexpected" : "admin.signIn.loading")}</Note>
      ) : (
        <ul className="flex flex-col divide-y divide-divider">
          {list.map((signIn) => (
            <SignInRow
              key={signIn.id}
              signIn={signIn}
              busy={busy}
              onEnd={() => void end([signIn.id ?? ""])}
            />
          ))}
        </ul>
      )}
      <Problem error={error} />
      <Note>{t("admin.account.signInsNote")}</Note>
    </Card>
  );
}

function SignInRow({ signIn, busy, onEnd }: { signIn: SignIn; busy: boolean; onEnd: () => void }) {
  const { t, i18n: current } = useTranslation();
  const found = browserOf(signIn.userAgent);
  const name = found
    ? t("admin.account.browserOn", { browser: found.browser, os: found.os })
    : t("admin.account.unknownBrowser");
  const when = (iso: string | undefined) =>
    iso
      ? new Date(iso).toLocaleString(current.language, {
          day: "numeric",
          month: "short",
          hour: "numeric",
          minute: "2-digit",
        })
      : "";
  const Icon = found && /Android|iOS/.test(found.os) ? Smartphone : Monitor;
  return (
    <li className="flex flex-wrap items-center gap-3 py-3 first:pt-0 last:pb-0">
      <span className="grid size-10 flex-none place-items-center rounded-control bg-subtle text-fg-muted">
        <Icon size={18} aria-hidden />
      </span>
      <span className="flex min-w-0 flex-1 flex-col">
        <b className="text-sm font-semibold text-fg">{name}</b>
        <span className="text-sm text-fg-muted">
          {t("admin.account.since", {
            start: when(signIn.startedAt),
            last: when(signIn.lastUsedAt),
          })}
        </span>
      </span>
      {signIn.current ? (
        <span className="rounded-full bg-success-tint px-2.5 py-1 text-xs font-semibold text-success-text">
          {t("admin.account.thisBrowser")}
        </span>
      ) : (
        <Button
          variant="ghost"
          size="sm"
          disabled={busy}
          onClick={onEnd}
          aria-label={t("admin.account.signOutOne", { name })}
        >
          {t("admin.shell.signOut")}
        </Button>
      )}
    </li>
  );
}
