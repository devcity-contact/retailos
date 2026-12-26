// Entry of the admin web app (WEB-02): one QueryClient for server state and the type-safe router
// generated from src/routes/ (../Doc/dev-guide.html#ts). ./i18n starts the UI language (WEB-04).
// AuthProvider knows who is signed in (ADMA-01); the router sends everyone else to sign-in.
import { applyTheme, ToastProvider } from "@retailos/ui";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { createRouter, RouterProvider } from "@tanstack/react-router";
import { useTranslation } from "@retailos/i18n";
import { StrictMode, useEffect, useMemo, useRef } from "react";
import { createRoot } from "react-dom/client";
import { reportUncaughtError, startErrorReporting } from "./errorReporting";
import "./i18n";
import { AuthProvider, useAuth, type Auth, type AuthState } from "./auth/AuthProvider";
import { sessionFrom, SessionContext } from "./session";
import { RouteError } from "./shell/RouteError";
import { routeTree } from "./routeTree.gen";
import "./styles.css";

// Error reports first, so a failure while starting is reported too (OBS-01); off without a DSN.
startErrorReporting();

// The theme picked on this device, or the system's, before the first render.
applyTheme();

const queryClient = new QueryClient({
  defaultOptions: {
    // Admin data changes rarely while a page is open; refetch after 30 s, not on every focus.
    queries: { staleTime: 30_000 },
  },
});

const router = createRouter({
  routeTree,
  // `auth` is filled in by <App>, which renders the router once it knows who is signed in.
  context: { queryClient, auth: undefined as unknown as Auth },
  // Loaders read through the QueryClient, so the router keeps no cache of its own.
  defaultPreloadStaleTime: 0,
  // "Not for you" for a page the person's role doesn't include (ADMA-04).
  defaultErrorComponent: RouteError,
  scrollRestoration: true,
});

declare module "@tanstack/react-router" {
  interface Register {
    router: typeof router;
  }
}

const root = document.getElementById("root");
if (!root) {
  throw new Error("index.html has no #root element");
}

/** The router with who is signed in: it moves pages when that changes (ADMA-01). */
function App() {
  const auth = useAuth();
  const { t } = useTranslation();
  const { state, signOut } = auth;

  // Pages and redirects follow who is signed in: when that changes, the router checks the current
  // page again (its guards read context.auth.state). Not when it is first shown, which loads with
  // the right context already, and where a reload could undo the first click.
  const shownFor = useRef<AuthState["status"] | null>(null);
  const { status } = state;
  useEffect(() => {
    if (status === "starting") return;
    if (shownFor.current !== null && shownFor.current !== status) void router.invalidate();
    shownFor.current = status;
  }, [status]);

  const session = useMemo(
    () => (state.status === "signedIn" ? sessionFrom(state.profile, () => void signOut()) : null),
    [state, signOut],
  );

  if (state.status === "starting") {
    return (
      <p role="status" className="grid h-dvh place-items-center text-sm text-fg-muted">
        {t("admin.signIn.loading")}
      </p>
    );
  }
  return (
    <SessionContext value={session}>
      <RouterProvider router={router} context={{ auth }} />
    </SessionContext>
  );
}

createRoot(root, { onUncaughtError: reportUncaughtError }).render(
  <StrictMode>
    <QueryClientProvider client={queryClient}>
      <AuthProvider>
        <ToastProvider>
          <App />
        </ToastProvider>
      </AuthProvider>
    </QueryClientProvider>
  </StrictMode>,
);
