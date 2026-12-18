// A-02 Two-step sign-in setup (ADMA-01, ../Doc/ui-screens.html; prototype #login): for someone whose
// role needs it and who hasn't set it up (AUTN-08). Sign-in gave them a token that works only here;
// with it the page gets a secret for the authenticator app (QR code, or the key to type), checks one
// code from the app, and shows the recovery codes once. Then they sign in again, with a code.
import { ApiError } from "@retailos/api-client";
import { useTranslation } from "@retailos/i18n";
import { Button, Form, FormError, FormSubmit, FormTextField, useZodForm } from "@retailos/ui";
import { useQuery } from "@tanstack/react-query";
import { createFileRoute, Navigate, useNavigate } from "@tanstack/react-router";
import { Download } from "lucide-react";
import { useState } from "react";
import { z } from "zod";
import { publicApi } from "../../auth/api";
import { useAuth, type PendingSetup } from "../../auth/AuthProvider";
import { QrCode } from "../../auth/QrCode";

/** The code the app shows was wrong (TwoStepService). */
const WRONG_CODE = "AUTH-005";

export const Route = createFileRoute("/_auth/mfa")({
  component: SetupPage,
});

function SetupPage() {
  const { pendingSetup } = useAuth();
  const [recoveryCodes, setRecoveryCodes] = useState<string[] | null>(null);
  // Only right after a sign-in that asked for it; the token is in memory, so a reload starts over.
  // Checked here, not in beforeLoad: sign-in sets it and moves here in one go, before the router's
  // context has caught up.
  if (!pendingSetup) return <Navigate to="/login" />;
  return recoveryCodes ? (
    <RecoveryCodes codes={recoveryCodes} setup={pendingSetup} />
  ) : (
    <ScanAndConfirm setup={pendingSetup} onConfirmed={setRecoveryCodes} />
  );
}

const bearer = (setup: PendingSetup) => ({ Authorization: `Bearer ${setup.token}` });

function ScanAndConfirm({
  setup,
  onConfirmed,
}: {
  setup: PendingSetup;
  onConfirmed: (codes: string[]) => void;
}) {
  const { t } = useTranslation();
  const navigate = useNavigate();
  // One secret per visit: never fetched again while the person is scanning it.
  const secret = useQuery({
    queryKey: ["two-step-setup", setup.token],
    queryFn: async () => {
      const { data } = await publicApi.POST("/api/v1/auth/mfa/setup", {
        headers: bearer(setup),
      });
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

  async function submit({ code }: { code: string }) {
    try {
      const { data } = await publicApi.POST("/api/v1/auth/mfa/confirm", {
        headers: bearer(setup),
        body: { code },
      });
      if (!data?.recoveryCodes) throw new Error("Confirm answered without recovery codes");
      onConfirmed(data.recoveryCodes);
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

  return (
    <>
      <div className="flex flex-col gap-1.5">
        <h1 className="text-2xl font-semibold text-fg">{t("admin.signIn.setupTitle")}</h1>
        <p className="text-sm text-fg-muted">{t("admin.signIn.setupLead")}</p>
      </div>
      {secret.data ? (
        <div className="flex flex-col items-center gap-4 sm:flex-row sm:items-center">
          <QrCode text={secret.data.uri} label={t("admin.signIn.qrLabel")} size={168} />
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
        <p className="text-sm text-fg-muted">{t("admin.signIn.loading")}</p>
      )}
      <Form form={form} onSubmit={submit}>
        <FormTextField
          name="code"
          label={t("admin.signIn.setupCode")}
          autoComplete="one-time-code"
          inputMode="numeric"
          maxLength={7}
          disabled={!secret.data}
        />
        <FormError />
        <FormSubmit size="lg" disabled={!secret.data}>
          {t("admin.signIn.setupVerify")}
        </FormSubmit>
      </Form>
      <Button variant="ghost" size="sm" onClick={() => void navigate({ to: "/login" })}>
        {t("admin.signIn.back")}
      </Button>
    </>
  );
}

function RecoveryCodes({ codes, setup }: { codes: string[]; setup: PendingSetup }) {
  const { t } = useTranslation();
  const { setPendingSetup, setNotice } = useAuth();
  const navigate = useNavigate();
  const [saved, setSaved] = useState(false);

  function download() {
    const file = new Blob([`RetailOS recovery codes for ${setup.email}\n\n${codes.join("\n")}\n`], {
      type: "text/plain",
    });
    const link = document.createElement("a");
    link.href = URL.createObjectURL(file);
    link.download = "retailos-recovery-codes.txt";
    link.click();
    URL.revokeObjectURL(link.href);
  }

  async function finish() {
    // The setup-only token is no use any more; sign-in asks again, with a code this time.
    setNotice({ kind: "twoStepOn", email: setup.email });
    setPendingSetup(null);
    await navigate({ to: "/login" });
  }

  return (
    <>
      <div className="flex flex-col gap-1.5">
        <h1 className="text-2xl font-semibold text-fg">{t("admin.signIn.codesTitle")}</h1>
        <p className="text-sm text-fg-muted">{t("admin.signIn.codesLead")}</p>
      </div>
      <ul
        aria-label={t("admin.signIn.codesTitle")}
        className="grid grid-cols-2 gap-2 rounded-control bg-subtle p-4 font-mono text-[15px] text-fg"
      >
        {codes.map((code) => (
          <li key={code}>{code}</li>
        ))}
      </ul>
      <Button variant="secondary" onClick={download}>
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
      <Button variant="primary" size="lg" disabled={!saved} onClick={() => void finish()}>
        {t("admin.signIn.finish")}
      </Button>
    </>
  );
}
