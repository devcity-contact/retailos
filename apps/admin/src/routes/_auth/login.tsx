// A-01 Login and the code step of A-02 (ADMA-01, ../Doc/ui-screens.html; prototype #login): e-mail
// and password, then the 6-digit code from the authenticator app, or a recovery code, for an
// account with two-step sign-in. The password stays in this page's memory only, for the code step.
// "Forgot password?" leads to reset (ADMA-02, routes/_auth/forgot-password).
import { useTranslation } from "@retailos/i18n";
import { Button, Form, FormError, FormSubmit, FormTextField, useZodForm } from "@retailos/ui";
import { createFileRoute, Link, redirect, useNavigate } from "@tanstack/react-router";
import { useEffect, useState } from "react";
import { z } from "zod";
import { publicApi } from "../../auth/api";
import { useAuth, type LoginNotice } from "../../auth/AuthProvider";
import { Notice } from "../../auth/parts";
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
    const { state } = context.auth;
    if (state.status === "signedIn") {
      // Just signed in to a shop whose setup isn't finished: the wizard first (ADMA-03).
      throw redirect({ href: state.setupDue ? "/onboarding" : safeRedirect(search.redirect) });
    }
  },
  component: LoginPage,
});

function LoginPage() {
  const auth = useAuth();
  const [codeFor, setCodeFor] = useState<Credentials | null>(null);
  const [lastEmail, setLastEmail] = useState<string | null>(null);
  // Another page sent them here (two-step sign-in turned on, a new password, an accepted
  // invitation): say so once, with the e-mail filled in when known.
  const [arrived] = useState(() => auth.notice);
  const { setNotice } = auth;
  useEffect(() => {
    if (arrived) setNotice(null);
  }, [arrived, setNotice]);
  const ended = auth.state.status === "signedOut" && auth.state.ended;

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
      email={lastEmail ?? arrived?.email ?? ""}
      notice={arrived ? arrived.kind : ended ? "ended" : null}
      onCodeNeeded={setCodeFor}
    />
  );
}

const NOTICES = {
  twoStepOn: "admin.signIn.setUpDone",
  passwordChanged: "admin.signIn.passwordChanged",
  invitationAccepted: "admin.signIn.invitationAccepted",
  emailConfirmed: "admin.signIn.emailConfirmed",
  ended: "admin.signIn.ended",
} as const;

function PasswordStep({
  email,
  notice,
  onCodeNeeded,
}: {
  email: string;
  notice: LoginNotice["kind"] | "ended" | null;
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
    // Checked on Continue, not on leaving a field: an error appearing under the e-mail as it loses
    // focus would move "Forgot password?" away from a click that has already started.
    { defaultValues: { email, password: "" }, mode: "onSubmit" },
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
      {notice && <Notice>{t(NOTICES[notice])}</Notice>}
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
        <Link
          to="/forgot-password"
          className="-mt-2 self-start text-sm font-semibold text-primary-text hover:underline"
        >
          {t("admin.signIn.forgot")}
        </Link>
        <FormError />
        <FormSubmit size="lg">{t("admin.signIn.continue")}</FormSubmit>
      </Form>
      <p className="text-center text-sm text-fg-muted">
        {t("admin.signIn.newShop")}{" "}
        <Link to="/signup" className="font-semibold text-primary-text hover:underline">
          {t("admin.signIn.createShop")}
        </Link>
      </p>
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
