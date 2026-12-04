// The register's first screen until device setup (R-01, REGA-03) replaces it: enough for both shells
// to build and start (WEB-08).
import { useTranslation } from "@retailos/i18n";

export function App() {
  const { t } = useTranslation();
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
