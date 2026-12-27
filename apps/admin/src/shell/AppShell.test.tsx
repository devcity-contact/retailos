// The admin shell (WEB-06), rendered with the app's real route tree in memory.
import { ToastProvider } from "@retailos/ui";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { createMemoryHistory, createRouter, RouterProvider } from "@tanstack/react-router";
import { cleanup, render, screen, within } from "@testing-library/react";
import { userEvent } from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { meets } from "../auth/permissions";
import { fakeAuth } from "../auth/testing";
import { routeTree } from "../routeTree.gen";
import { sampleSession, SessionContext, sessionWith, type Session } from "../session";
import { NAV } from "./nav";

// No server here: every call the pages make gets 404, e.g. the dashboard's setup card.
vi.mock("../auth/api", async () => {
  const { createApiClient } = await import("@retailos/api-client");
  const api = createApiClient({
    baseUrl: "https://api.example.lk",
    fetch: () => Promise.resolve(new Response("not found", { status: 404 })),
  });
  return { api, publicApi: api, API_URL: "https://api.example.lk" };
});

async function renderApp(path = "/", session: Session = sampleSession) {
  const queryClient = new QueryClient();
  const router = createRouter({
    routeTree,
    context: { queryClient, auth: fakeAuth() },
    history: createMemoryHistory({ initialEntries: [path] }),
  });
  render(
    <SessionContext value={session}>
      <QueryClientProvider client={queryClient}>
        <ToastProvider>
          <RouterProvider router={router} />
        </ToastProvider>
      </QueryClientProvider>
    </SessionContext>,
  );
  await screen.findByRole("heading", { level: 1 });
  return router;
}

/** The first match: controls the phone drawer also holds appear twice. */
function first<T>(items: T[]): T {
  const [item] = items;
  if (item === undefined) throw new Error("nothing found");
  return item;
}

const sidebar = () => first(screen.getAllByRole("navigation", { name: "Main navigation" }));

describe("sidebar", () => {
  it("lists every entry of the five groups; only built screens are links", async () => {
    await renderApp();
    const nav = sidebar();
    const entries = NAV.flatMap(({ items }) => items);
    const built = entries.filter((item) => item.to);

    expect(within(nav).getAllByRole("link")).toHaveLength(built.length);
    expect(nav.querySelectorAll('[aria-disabled="true"]')).toHaveLength(
      entries.length - built.length,
    );
    for (const group of ["Main", "Inventory", "Finance", "Management", "Setup"]) {
      expect(within(nav).getByText(group)).toBeInTheDocument();
    }
    expect(within(nav).getByText("Stock").parentElement).toHaveTextContent("(Coming soon)");
  });

  it("marks the current page", async () => {
    await renderApp();
    expect(within(sidebar()).getByRole("link", { name: "Dashboard" })).toHaveAttribute(
      "data-status",
      "active",
    );
  });

  it("collapses to a rail and remembers it", async () => {
    await renderApp();
    const toggle = screen.getByRole("button", { name: "Collapse sidebar" });
    await userEvent.click(toggle);
    expect(screen.getByRole("button", { name: "Expand sidebar" })).toHaveAttribute(
      "aria-pressed",
      "true",
    );
    expect(localStorage.getItem("retailos.admin.sidebar")).toBe("collapsed");
  });
});

describe("sidebar by permissions (ADMA-04)", () => {
  it("shows someone only what their role is for, and hides empty groups", async () => {
    await renderApp("/", sessionWith("user.manage", "report.view"));

    expect(within(sidebar()).getByText("Dashboard")).toBeInTheDocument();
    expect(within(sidebar()).getByText("Staff")).toBeInTheDocument();
    expect(within(sidebar()).getByText("Reports")).toBeInTheDocument();
    expect(within(sidebar()).getByText("Sales")).toBeInTheDocument();
    expect(within(sidebar()).queryByText("Products")).toBeNull();
    expect(within(sidebar()).queryByText("Audit log")).toBeNull();
    expect(within(sidebar()).queryByText("Setup")).toBeNull();
  });

  it("shows the shop-wide pages only to someone with the permission in every branch", async () => {
    const inKandy = (...permissions: string[]): Session => {
      const held = permissions.map((permission) => ({
        permission,
        allBranches: false,
        branchIds: ["0193f6c2-0000-7000-8000-0000000000b2"],
      }));
      return { ...sampleSession, permissions: held, can: (needs) => meets(held, needs) };
    };
    await renderApp("/", inKandy("tenant.settings"));

    expect(within(sidebar()).queryByText("Business")).toBeNull();
    expect(within(sidebar()).queryByText("Receipts")).toBeNull();
    expect(within(sidebar()).queryByText("Branches")).toBeNull();
    cleanup();

    // A branch manager's devices: Branches lists only the branches they manage (A-81).
    await renderApp("/", inKandy("tenant.settings", "device.manage"));
    expect(within(sidebar()).getByText("Branches")).toBeInTheDocument();
    expect(within(sidebar()).queryByText("Business")).toBeNull();
  });

  it("shows a cashier only the dashboard", async () => {
    await renderApp("/", sessionWith("sale.create", "shift.open_close"));

    expect(
      within(sidebar())
        .getAllByRole("link")
        .map((link) => link.textContent),
    ).toEqual(["Dashboard"]);
  });
});

describe("top bar", () => {
  it("shows the page title, in the browser tab too", async () => {
    await renderApp();
    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent("Dashboard");
    expect(document.title).toBe("Dashboard · RetailOS Admin");
  });

  it("keeps the picked branch in the URL and shows it on the user card", async () => {
    const router = await renderApp();
    const select = first(screen.getAllByRole("combobox", { name: "Branch" }));
    await userEvent.selectOptions(select, "KDY01");

    expect(router.state.location.search).toEqual({ branch: "KDY01" });
    expect(screen.getByText("Owner · KDY01")).toBeInTheDocument();
  });

  it("ignores a branch the user doesn't have", async () => {
    await renderApp("/?branch=NOPE1");
    const select = first(screen.getAllByRole("combobox", { name: "Branch" }));
    expect(select).toHaveValue("");
  });

  it("switches the language of every label", async () => {
    await renderApp();
    await userEvent.click(first(screen.getAllByRole("button", { name: "සිංහල" })));

    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent("උපකරණ පුවරුව");
    expect(document.documentElement.lang).toBe("si");
    expect(localStorage.getItem("retailos.language")).toBe("si");
  });

  it("switches between light and dark and remembers it", async () => {
    await renderApp();
    await userEvent.click(screen.getByRole("button", { name: "Switch to dark theme" }));
    expect(document.documentElement.dataset["theme"]).toBe("dark");
    expect(localStorage.getItem("retailos.theme")).toBe("dark");
    expect(screen.getByRole("button", { name: "Switch to light theme" })).toBeInTheDocument();
  });
});

it("opens the menu drawer on a phone and closes it after following a link", async () => {
  await renderApp("/?branch=CMB01");
  await userEvent.click(screen.getByRole("button", { name: "Menu" }));

  const drawer = screen.getByRole("dialog", { name: "Main navigation" });
  expect(within(drawer).getByRole("combobox", { name: "Branch" })).toHaveValue("CMB01");
  await userEvent.click(within(drawer).getByRole("link", { name: "Dashboard" }));
  expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
});

it("shows the not-found page outside the shell", async () => {
  await renderApp("/no-such-page");
  expect(screen.getByRole("heading", { name: "Page not found" })).toBeInTheDocument();
  expect(screen.queryByRole("navigation", { name: "Main navigation" })).not.toBeInTheDocument();
});
