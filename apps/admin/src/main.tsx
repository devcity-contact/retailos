// Entry of the admin web app (WEB-02): one QueryClient for server state and the type-safe router
// generated from src/routes/ (../Doc/dev-guide.html#ts). ./i18n starts the UI language (WEB-04).
import { ToastProvider } from "@retailos/ui";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { createRouter, RouterProvider } from "@tanstack/react-router";
import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import "./i18n";
import { routeTree } from "./routeTree.gen";
import "./styles.css";

const queryClient = new QueryClient({
  defaultOptions: {
    // Admin data changes rarely while a page is open; refetch after 30 s, not on every focus.
    queries: { staleTime: 30_000 },
  },
});

const router = createRouter({
  routeTree,
  context: { queryClient },
  // Loaders read through the QueryClient, so the router keeps no cache of its own.
  defaultPreloadStaleTime: 0,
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

createRoot(root).render(
  <StrictMode>
    <QueryClientProvider client={queryClient}>
      <ToastProvider>
        <RouterProvider router={router} />
      </ToastProvider>
    </QueryClientProvider>
  </StrictMode>,
);
