// R-01 Device setup (REGA-03): the enrollment code from the back office (A-81) links this register
// to its shop, branch and register. The shell makes the key pair and calls the server; this screen
// only sends the code. Downloading the catalog and testing the hardware come with their tasks.
import { useTranslation } from "@retailos/i18n";
import { Button, TextField } from "@retailos/ui";
import { useState, type FormEvent } from "react";
import type { EnrollProblem, Enrollment, Shell } from "../../shell";

/** 12 letters and digits, with or without the dashes the back office shows. */
const CODE = /^[A-Z0-9]{12}$/;

export function DeviceSetup({
  shell,
  onEnrolled,
}: {
  shell: Shell;
  onEnrolled: (device: Enrollment) => void;
}) {
  const { t } = useTranslation();
  const [code, setCode] = useState("");
  const [problem, setProblem] = useState<EnrollProblem>();
  const [busy, setBusy] = useState(false);

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (busy) return;
    if (!CODE.test(code.replace(/[\s-]/g, "").toUpperCase())) {
      setProblem("CODE_FORMAT");
      return;
    }
    setBusy(true);
    setProblem(undefined);
    try {
      const result = await shell.enroll(code);
      if (result.ok) onEnrolled(result.device);
      else setProblem(result.problem);
    } catch {
      setProblem("FAILED");
    } finally {
      setBusy(false);
    }
  }

  return (
    <main className="grid min-h-dvh place-items-center p-6">
      <form onSubmit={submit} noValidate className="flex w-full max-w-md flex-col gap-5">
        <div className="flex flex-col gap-2">
          <h1 className="m-0 text-2xl/8 font-semibold">{t("register.setup.title")}</h1>
          <p className="m-0 text-base text-fg-muted">{t("register.setup.lead")}</p>
        </div>
        <TextField
          label={t("register.setup.code")}
          hint={t("register.setup.codeHint")}
          error={problem === "CODE_FORMAT" ? t("register.setup.CODE_FORMAT") : undefined}
          value={code}
          onChange={(event) => setCode(event.target.value.toUpperCase())}
          autoComplete="off"
          autoCapitalize="characters"
          spellCheck={false}
          maxLength={20}
          autoFocus
          className="[&_input]:font-mono [&_input]:tracking-wider"
        />
        {problem && problem !== "CODE_FORMAT" && (
          <p role="alert" className="m-0 text-sm font-semibold text-error-text">
            {t(`register.setup.${problem}`)}
          </p>
        )}
        <Button type="submit" variant="primary" disabled={busy}>
          {busy ? t("register.setup.enrolling") : t("register.setup.enroll")}
        </Button>
      </form>
    </main>
  );
}
