// A-01 Login and the code step of A-02 (ADMA-01, ../Doc/ui-screens.html; prototype #login): e-mail
// and password, then the 6-digit code from the authenticator app, or a recovery code, for an
// account with two-step sign-in. The password stays in this page's memory only, for the code step.
// Reset password and invitations come with ADMA-02.
import { useTranslation } from "@retailos/i18n";
import { Button, Form, FormError, FormSubmit, FormTextField, useZodForm } from "@retailos/ui";
import { createFileRoute, redirect, useNavigate } from "@tanstack/react-router";
import { Info } from "lucide-react";
import { useEffect, useState, type ReactNode } from "react";
import { z } from "zod";
import { publicApi } from "../../auth/api";
import { useAuth } from "../../auth/AuthProvider";
import { signIn, type Credentials } from "../../auth/signIn";

/** Only a path of this app: never another site (an open redirect). */
export function safeRedirect(target: string | undefined): string {
  return target && target.startsWith("/") && !target.startsWith("//") && !target.startsWith("/\\")
    ? target
    : "/";
}

export const Route = createFileRoute("/_auth/login")({
  validateSearch: z.object({ redirect: z.string().optional() }),
  // Someone already signed in goes where they were heading.
  beforeLoad: ({ context, search }) => {
    if (context.auth.state.status === "signedIn") {
      throw redirect({ href: safeRedirect(search.redirect) });
    }
  },
  component: LoginPage,
});

function LoginPage() {
  const auth = useAuth();
  const [codeFor, setCodeFor] = useState<Credentials | null>(null);
  const [lastEmail, setLastEmail] = useState<string | null>(null);
  // Two-step sign-in has just been turned on (/mfa): sign in again, with the e-mail filled in.
  const [setUp] = useState(() => (auth.pendingSetup?.done ? auth.pendingSetup.email : null));
  const { setPendingSetup } = auth;
  useEffect(() => {
    if (setUp) setPendingSetup(null);
  }, [setUp, setPendingSetup]);

  return codeFor ? (
    <CodeStep
      credentials={codeFor}
      onBack={() => {
        setLastEmail(codeFor.email);
        setCodeFor(null);
      }}
    />
  ) : (
    <PasswordStep
      email={lastEmail ?? setUp ?? ""}
      notice={
        setUp ? "setUp" : auth.state.status === "signedOut" && auth.state.ended ? "ended" : null
      }
      onCodeNeeded={setCodeFor}
    />
  );
}

function Notice({ children }: { children: ReactNode }) {
  return (
    <div className="flex items-start gap-2 rounded-control bg-primary-tint px-4 py-3 text-sm text-primary-text">
      <Info size={18} aria-hidden className="mt-px flex-none" />
      <span>{children}</span>
    </div>
  );
}

function PasswordStep({
  email,
  notice,
  onCodeNeeded,
}: {
  email: string;
  notice: "setUp" | "ended" | null;
  onCodeNeeded: (credentials: Credentials) => void;
}) {
  const { t } = useTranslation();
  const auth = useAuth();
  const navigate = useNavigate();
  const form = useZodForm(
    z.object({
      email: z.string().trim().pipe(z.email()),
      password: z.string().min(1),
    }),
    { defaultValues: { email, password: "" } },
  );

  async function submit(values: { email: string; password: string }) {
    const outcome = await signIn(publicApi, auth, values);
    if (outcome === "codeNeeded") onCodeNeeded(values);
    if (outcome === "setupNeeded") await navigate({ to: "/mfa" });
  }

  return (
    <>
      <div className="flex flex-col gap-1.5">
        <h1 className="text-2xl font-semibold text-fg">{t("admin.signIn.title")}</h1>
        <p className="text-sm text-fg-muted">{t("admin.signIn.lead")}</p>
      </div>
      {notice && (
        <Notice>{t(notice === "setUp" ? "admin.signIn.setUpDone" : "admin.signIn.ended")}</Notice>
      )}
      <Form form={form} onSubmit={submit}>
        <FormTextField
          name="email"
          label={t("admin.signIn.email")}
          type="email"
          autoComplete="username"
          inputMode="email"
          autoFocus={!email}
        />
        <FormTextField
          name="password"
          label={t("admin.signIn.password")}
          type="password"
          autoComplete="current-password"
          autoFocus={Boolean(email)}
        />
        <FormError />
        <FormSubmit size="lg">{t("admin.signIn.continue")}</FormSubmit>
      </Form>
    </>
  );
}

function CodeStep({ credentials, onBack }: { credentials: Credentials; onBack: () => void }) {
  const { t } = useTranslation();
  const [recovery, setRecovery] = useState(false);
  return (
    <>
      <div className="flex flex-col gap-1.5">
        <h1 className="text-2xl font-semibold text-fg">{t("admin.signIn.codeTitle")}</h1>
        <p className="text-sm text-fg-muted">
          {t(recovery ? "admin.signIn.recoveryLead" : "admin.signIn.codeLead", {
            email: credentials.email,
          })}
        </p>
      </div>
      {recovery ? (
        <RecoveryCodeForm key="recovery" credentials={credentials} />
      ) : (
        <AppCodeForm key="app" credentials={credentials} />
      )}
      <div className="flex flex-wrap justify-between gap-2">
        <Button variant="ghost" size="sm" onClick={() => setRecovery(!recovery)}>
          {t(recovery ? "admin.signIn.useApp" : "admin.signIn.useRecovery")}
        </Button>
        <Button variant="ghost" size="sm" onClick={onBack}>
          {t("admin.signIn.back")}
        </Button>
      </div>
    </>
  );
}

/** The 6-digit code the authenticator app shows now; spaces are left out, as in "123 456". */
function AppCodeForm({ credentials }: { credentials: Credentials }) {
  const { t } = useTranslation();
  const auth = useAuth();
  const form = useZodForm(
    z.object({
      code: z
        .string()
        .transform((code) => code.replace(/\s/g, ""))
        .pipe(z.string().regex(/^\d{6}$/, t("admin.signIn.sixDigits"))),
    }),
    { defaultValues: { code: "" } },
  );

  async function submit({ code }: { code: string }) {
    const outcome = await signIn(publicApi, auth, { ...credentials, totpCode: code });
    if (outcome === "codeNeeded") {
      form.setError(
        "code",
        { type: "server", message: t("admin.signIn.wrongCode") },
        { shouldFocus: true },
      );
    }
  }

  return (
    <Form form={form} onSubmit={submit}>
      <FormTextField
        name="code"
        label={t("admin.signIn.code")}
        autoComplete="one-time-code"
        inputMode="numeric"
        maxLength={7}
        autoFocus
      />
      <FormError />
      <FormSubmit size="lg">{t("admin.signIn.verify")}</FormSubmit>
    </Form>
  );
}

/** One of the recovery codes saved when two-step sign-in was set up; each works once. */
function RecoveryCodeForm({ credentials }: { credentials: Credentials }) {
  const { t } = useTranslation();
  const auth = useAuth();
  const form = useZodForm(z.object({ code: z.string().trim().min(1).max(32) }), {
    defaultValues: { code: "" },
  });

  async function submit({ code }: { code: string }) {
    const outcome = await signIn(publicApi, auth, { ...credentials, recoveryCode: code });
    if (outcome === "codeNeeded") {
      form.setError(
        "code",
        { type: "server", message: t("admin.signIn.wrongRecovery") },
        { shouldFocus: true },
      );
    }
  }

  return (
    <Form form={form} onSubmit={submit}>
      <FormTextField
        name="code"
        label={t("admin.signIn.recoveryCode")}
        autoComplete="off"
        maxLength={32}
        autoFocus
      />
      <FormError />
      <FormSubmit size="lg">{t("admin.signIn.verify")}</FormSubmit>
    </Form>
  );
}
