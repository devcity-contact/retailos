// The root route: every admin page renders inside it. The shell (sidebar, top bar, branch switcher,
// language switch) is WEB-06.
import { useTranslation } from "@retailos/i18n";
import type { QueryClient } from "@tanstack/react-query";
import { createRootRouteWithContext, Link, Outlet } from "@tanstack/react-router";
import type { Auth } from "../auth/AuthProvider";

export interface RouterContext {
  queryClient: QueryClient;
  /** Who is signed in (ADMA-01): the pages inside the shell need someone. */
  auth: Auth;
}

export const Route = createRootRouteWithContext<RouterContext>()({
  component: RootLayout,
  notFoundComponent: NotFound,
});

function RootLayout() {
  return (
    <main>
      <Outlet />
    </main>
  );
}

function NotFound() {
  const { t } = useTranslation();
  return (
    <section>
      <h1>{t("admin.notFound.title")}</h1>
      <Link to="/">{t("admin.notFound.back")}</Link>
    </section>
  );
}
