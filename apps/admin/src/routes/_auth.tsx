// The pages before sign-in (ADMA-01): one card in the middle of the screen, as in the prototype
// (../Doc/prototype/index.html#login), with the language switch, since sign-in comes first.
import { useTranslation } from "@retailos/i18n";
import { createFileRoute, Outlet } from "@tanstack/react-router";
import { Store } from "lucide-react";
import { LanguageSwitch } from "../shell/AppShell";

export const Route = createFileRoute("/_auth")({
  component: AuthLayout,
});

function AuthLayout() {
  const { t } = useTranslation();
  return (
    <div className="flex min-h-dvh flex-col bg-canvas">
      <header className="flex items-center justify-between gap-4 px-4 py-3 md:px-6">
        <span className="flex items-center gap-2 text-[15px] font-semibold text-fg">
          <span className="grid size-8 place-items-center rounded-button bg-primary text-on-primary">
            <Store size={18} aria-hidden />
          </span>
          {t("admin.signIn.product")}
        </span>
        <LanguageSwitch />
      </header>
      <main className="flex flex-1 items-start justify-center px-4 py-8 md:items-center">
        <div className="flex w-full max-w-[440px] flex-col gap-5 rounded-card border border-divider bg-surface p-6 shadow-card md:p-8">
          <Outlet />
        </div>
      </main>
    </div>
  );
}
