// The register's first screen until device setup (R-01, REGA-03) replaces it: enough for both shells
// to build and start (WEB-08). If the Windows shell can't open the encrypted local database
// (REGA-02), it says why instead, and what to do.
import { useTranslation } from "@retailos/i18n";
import { useEffect, useState } from "react";
import { shell, type DatabaseProblem } from "./shell";

export function App() {
  const { t } = useTranslation();
  const [problem, setProblem] = useState<DatabaseProblem>();

  useEffect(() => {
    let current = true;
    void shell()
      ?.info()
      .then(({ database }) => {
        if (current && !database.ready) setProblem(database.problem);
      });
    return () => {
      current = false;
    };
  }, []);

  if (problem) {
    return (
      <main className="grid min-h-dvh place-items-center p-6">
        <div role="alert" className="flex max-w-md flex-col gap-3 text-center">
          <h1 className="m-0 text-2xl/8 font-semibold">{t("register.database.title")}</h1>
          <p className="m-0 text-base">{t(`register.database.${problem}`)}</p>
          <p className="m-0 text-[13px] text-fg-muted">
            {t("register.database.code", { code: problem })}
          </p>
        </div>
      </main>
    );
  }
  return (
    <main className="grid min-h-dvh place-items-center p-6">
      <div className="flex max-w-sm flex-col items-center gap-4 text-center">
        <span className="grid size-14 place-items-center rounded-card bg-primary text-2xl font-bold text-on-primary">
          R
        </span>
        <h1 className="m-0 text-2xl/8 font-semibold">RetailOS Register</h1>
        <p className="m-0 text-base text-fg-muted">{t("register.start.setUp")}</p>
      </div>
    </main>
  );
}
