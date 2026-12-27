// A-82 Staff in the DOM with the app's real routes (ADMA-07), against a fake server.
import { createApiClient } from "@retailos/api-client";
import { ToastProvider } from "@retailos/ui";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { createMemoryHistory, createRouter, RouterProvider } from "@tanstack/react-router";
import { render, screen, waitFor, within } from "@testing-library/react";
import { userEvent } from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { AuthContext } from "../auth/AuthProvider";
import type { Profile } from "../auth/session";
import { fakeAuth, ownerProfile, profileWith, sampleProfile } from "../auth/testing";
import { routeTree } from "../routeTree.gen";
import { sessionFrom, SessionContext } from "../session";
import { RouteError } from "../shell/RouteError";
import { ALL, mayGive, scopesFor } from "./grants";

const KANDY = "0193f6c2-0000-7000-8000-0000000000b2";
const GALLE = "0193f6c2-0000-7000-8000-0000000000b3";
const OWNER = "role-owner";
const MANAGER = "role-manager";
const CASHIER = "role-cashier";
const SENIOR = "role-senior";

type Row = Record<string, unknown>;

const server = vi.hoisted(() => ({
  users: [] as Row[],
  roles: [] as Row[],
  refuseRole: false,
  pages: false,
  sent: [] as {
    method: string;
    path: string;
    query: URLSearchParams;
    ifMatch: string | null;
    body: unknown;
  }[],
}));

vi.mock("../auth/api", () => {
  const json = (body: unknown, status = 200) =>
    new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json" } });
  const fetch = async (input: RequestInfo | URL) => {
    const request = input as Request;
    const url = new URL(request.url);
    const path = url.pathname;
    const text = await request.text();
    const body = (text ? JSON.parse(text) : undefined) as Row | undefined;
    server.sent.push({
      method: request.method,
      path,
      query: url.searchParams,
      ifMatch: request.headers.get("If-Match"),
      body,
    });
    const userId = /^\/api\/v1\/users\/([^/]+)/.exec(path)?.[1];
    const user = server.users.find((u) => u["id"] === userId);
    const roleName = (id: unknown) => server.roles.find((r) => r["id"] === id)?.["name"];
    if (user && path.endsWith("/pin")) return new Response(null, { status: 204 });
    if (user && path.endsWith("/deactivate")) {
      user["status"] = "DEACTIVATED";
      return new Response(null, { status: 204 });
    }
    if (user && request.method === "PUT") {
      Object.assign(user, {
        fullName: body?.["fullName"],
        roles: (body?.["roles"] as Row[]).map((g) => ({ ...g, roleName: roleName(g["roleId"]) })),
        version: Number(user["version"]) + 1,
      });
      return json(user);
    }
    switch (`${request.method} ${path}`) {
      case "GET /api/v1/users": {
        const q = url.searchParams.get("q")?.toLowerCase();
        const status = url.searchParams.get("status");
        const items = server.users.filter(
          (u) =>
            (!q || String(u["fullName"]).toLowerCase().includes(q)) &&
            (!status || u["status"] === status),
        );
        if (server.pages && !url.searchParams.get("cursor")) {
          return json({ items: items.slice(0, 1), last: false, nextCursor: "next-1" });
        }
        return json({ items: server.pages ? items.slice(1) : items, last: true });
      }
      case "POST /api/v1/users": {
        const made = {
          id: "u-new",
          fullName: body?.["fullName"],
          ...(body?.["email"] ? { email: body["email"] } : {}),
          status: body?.["email"] ? "INVITED" : "ACTIVE",
          roles: (body?.["roles"] as Row[]).map((g) => ({ ...g, roleName: roleName(g["roleId"]) })),
          version: 0,
        };
        server.users.push(made);
        return json(made, 201);
      }
      case "GET /api/v1/roles":
        return json(server.roles);
      case "POST /api/v1/roles":
        if (server.refuseRole) {
          return new Response(
            JSON.stringify({
              title: "Not in your plan",
              status: 403,
              code: "PLAN-001",
              detail: "Custom roles start at the Business plan.",
            }),
            { status: 403, headers: { "content-type": "application/problem+json" } },
          );
        }
        server.roles.push({ id: "role-new", builtIn: false, version: 0, ...body });
        return json(server.roles.at(-1), 201);
      case `PUT /api/v1/roles/${SENIOR}`:
        return json({ id: SENIOR, builtIn: false, version: 2, ...body });
      case "GET /api/v1/permissions":
        return json([
          { key: "sale.create", area: "SALES", description: "Sell at the till" },
          { key: "shift.open_close", area: "CASH", description: "Open and close shifts" },
          { key: "report.view", area: "REPORTS", description: "See reports" },
          { key: "user.manage", area: "ADMIN", description: "Manage staff" },
        ]);
      default:
        return new Response("not found", { status: 404 });
    }
  };
  const api = createApiClient({ baseUrl: "https://api.example.lk", fetch });
  return { api, publicApi: api, API_URL: "https://api.example.lk" };
});

beforeEach(() => {
  server.roles = [
    {
      id: OWNER,
      name: "Owner",
      builtIn: true,
      version: 0,
      permissions: ["sale.create", "shift.open_close", "report.view", "user.manage"],
    },
    {
      id: MANAGER,
      name: "Manager",
      builtIn: true,
      version: 0,
      permissions: ["sale.create", "shift.open_close", "report.view", "user.manage"],
    },
    {
      id: CASHIER,
      name: "Cashier",
      builtIn: true,
      version: 0,
      permissions: ["sale.create", "shift.open_close"],
    },
    {
      id: SENIOR,
      name: "Senior cashier",
      builtIn: false,
      version: 1,
      permissions: ["sale.create", "shift.open_close", "report.view"],
    },
  ];
  server.users = [
    {
      id: sampleProfile.id,
      fullName: "Sachini Kumari",
      email: "sachini@example.lk",
      status: "ACTIVE",
      roles: [{ roleId: OWNER, roleName: "Owner" }],
      version: 0,
    },
    {
      id: "u-nimal",
      fullName: "Nimal Perera",
      status: "ACTIVE",
      roles: [
        { roleId: CASHIER, roleName: "Cashier", branchId: GALLE },
        { roleId: CASHIER, roleName: "Cashier", branchId: KANDY },
      ],
      version: 2,
    },
    {
      id: "u-kamala",
      fullName: "Kamala Silva",
      email: "kamala@example.lk",
      status: "INVITED",
      roles: [{ roleId: MANAGER, roleName: "Manager", branchId: KANDY }],
      version: 0,
    },
  ];
  server.refuseRole = false;
  server.pages = false;
  server.sent = [];
});

async function renderPage(profile: Profile = ownerProfile) {
  const auth = fakeAuth({ status: "signedIn", profile });
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const router = createRouter({
    routeTree,
    context: { queryClient, auth },
    history: createMemoryHistory({ initialEntries: ["/settings/users"] }),
    defaultErrorComponent: RouteError,
  });
  render(
    <SessionContext value={sessionFrom(profile, () => undefined)}>
      <AuthContext value={auth}>
        <QueryClientProvider client={queryClient}>
          <ToastProvider>
            <RouterProvider router={router} />
          </ToastProvider>
        </QueryClientProvider>
      </AuthContext>
    </SessionContext>,
  );
  await screen.findByRole("heading", { level: 1 });
}

const sent = (method: string, path: string) =>
  server.sent.filter((r) => r.method === method && r.path === path);
const lastList = () => sent("GET", "/api/v1/users").at(-1)?.query;
const person = (name: RegExp) => screen.findByRole("button", { name });
const panel = (name: string) => screen.findByRole("region", { name });

/** A Galle branch manager: user.manage and a cashier's permissions in Galle only. */
const galleManager: Profile = {
  ...sampleProfile,
  permissions: ["user.manage", "sale.create", "shift.open_close"].map((permission) => ({
    permission,
    allBranches: false,
    branchIds: [GALLE],
  })),
};

describe("A-82 staff: users", () => {
  it("lists people with their roles, where each applies, and their state", async () => {
    await renderPage();

    const nimal = await person(/Nimal Perera/);
    expect(nimal).toHaveTextContent("Cashier · GAL01, Cashier · KDY01");
    expect(nimal).toHaveTextContent("Active");
    expect(await person(/Kamala Silva/)).toHaveTextContent("kamala@example.lk — Manager · KDY01");
    expect(await person(/Sachini Kumari/)).toHaveTextContent("Owner · All branches");
    expect(lastList()?.get("sort")).toBe("fullName");
  });

  it("searches by name and shows one state only", async () => {
    await renderPage();
    await person(/Nimal Perera/);

    await userEvent.type(screen.getByLabelText("Search"), "kam");
    await waitFor(() => expect(lastList()?.get("q")).toBe("kam"));
    expect(await person(/Kamala Silva/)).toBeInTheDocument();
    await waitFor(() => expect(screen.queryByRole("button", { name: /Nimal/ })).toBeNull());

    await userEvent.selectOptions(screen.getByLabelText("Show"), "INVITED");
    await waitFor(() => expect(lastList()?.get("status")).toBe("INVITED"));
  });

  it("loads the next page on request", async () => {
    server.pages = true;
    await renderPage();
    await person(/Sachini Kumari/);
    expect(screen.queryByRole("button", { name: /Nimal/ })).toBeNull();

    await userEvent.click(screen.getByRole("button", { name: "Show more" }));

    expect(await person(/Nimal Perera/)).toBeInTheDocument();
    expect(lastList()?.get("cursor")).toBe("next-1");
  });

  it("changes a person's name and the branch of a role, with the version it read", async () => {
    await renderPage();
    await userEvent.click(await person(/Nimal Perera/));
    const card = await panel("Nimal Perera");

    const name = within(card).getByLabelText("Full name");
    await userEvent.clear(name);
    await userEvent.type(name, "Nimal P. Perera");
    const wheres = within(card).getAllByLabelText("Where");
    await userEvent.selectOptions(wheres[1] as HTMLElement, "CMB01");
    await userEvent.click(within(card).getByRole("button", { name: "Save" }));

    expect(await screen.findByText("Nimal P. Perera saved")).toBeInTheDocument();
    expect(sent("PUT", "/api/v1/users/u-nimal")[0]).toMatchObject({
      ifMatch: '"2"',
      body: {
        fullName: "Nimal P. Perera",
        roles: [
          { roleId: CASHIER, branchId: GALLE },
          { roleId: CASHIER, branchId: "0193f6c2-0000-7000-8000-0000000000b1" },
        ],
      },
    });
  });

  it("won't save someone without a role", async () => {
    await renderPage();
    await userEvent.click(await person(/Kamala Silva/));
    const card = await panel("Kamala Silva");

    await userEvent.click(within(card).getByRole("button", { name: "Remove Manager · KDY01" }));
    await userEvent.click(within(card).getByRole("button", { name: "Save" }));

    expect(await within(card).findByText("Give them at least one role.")).toBeInTheDocument();
    expect(sent("PUT", "/api/v1/users/u-kamala")).toHaveLength(0);
  });

  it("invites someone with an e-mail, in their language", async () => {
    await renderPage();
    await userEvent.click(await screen.findByRole("button", { name: "Add staff" }));
    const dialog = await screen.findByRole("dialog", { name: "Add staff" });

    await userEvent.type(within(dialog).getByLabelText("Full name"), "Ruwan Jayasuriya");
    await userEvent.type(within(dialog).getByLabelText("E-mail (optional)"), "ruwan@example.lk");
    await userEvent.selectOptions(within(dialog).getByLabelText("Role"), MANAGER);
    await userEvent.selectOptions(within(dialog).getByLabelText("Where"), "KDY01");
    await userEvent.selectOptions(within(dialog).getByLabelText(/Language/), "si");
    await userEvent.click(within(dialog).getByRole("button", { name: "Add staff" }));

    expect(
      await screen.findByText(/Ruwan Jayasuriya invited: a link to choose a password/),
    ).toBeInTheDocument();
    expect(sent("POST", "/api/v1/users")[0]?.body).toEqual({
      fullName: "Ruwan Jayasuriya",
      email: "ruwan@example.lk",
      language: "si",
      roles: [{ roleId: MANAGER, branchId: KANDY }],
    });
    expect(screen.queryByRole("dialog", { name: /Set a PIN/ })).toBeNull();
  });

  it("adds a register-only person without an e-mail, then asks for their PIN", async () => {
    await renderPage();
    await userEvent.click(await screen.findByRole("button", { name: "Add staff" }));
    const dialog = await screen.findByRole("dialog", { name: "Add staff" });
    await userEvent.type(within(dialog).getByLabelText("Full name"), "Dilani Fernando");
    await userEvent.selectOptions(within(dialog).getByLabelText("Role"), CASHIER);
    await userEvent.click(within(dialog).getByRole("button", { name: "Add staff" }));

    const pin = await screen.findByRole("dialog", { name: "Set a PIN for Dilani Fernando" });
    expect(sent("POST", "/api/v1/users")[0]?.body).not.toHaveProperty("email");

    await userEvent.type(within(pin).getByLabelText("New PIN"), "12a");
    await userEvent.click(within(pin).getByRole("button", { name: "Set PIN" }));
    expect(await within(pin).findByText("Use 4 to 6 digits")).toBeInTheDocument();
    expect(sent("PUT", "/api/v1/users/u-new/pin")).toHaveLength(0);

    const field = within(pin).getByLabelText("New PIN");
    await userEvent.clear(field);
    await userEvent.type(field, "5831");
    await userEvent.click(within(pin).getByRole("button", { name: "Set PIN" }));

    expect(await screen.findByText("New PIN set for Dilani Fernando")).toBeInTheDocument();
    expect(sent("PUT", "/api/v1/users/u-new/pin")[0]?.body).toEqual({ pin: "5831" });
  });

  it("asks before deactivating, and never offers it for yourself", async () => {
    await renderPage();
    await userEvent.click(await person(/Sachini Kumari/));
    const mine = await panel("Sachini Kumari");
    expect(within(mine).queryByRole("button", { name: "Deactivate" })).toBeNull();
    expect(within(mine).getByText(/You can't change your own roles/)).toBeInTheDocument();
    expect(within(mine).queryByLabelText("Role")).toBeNull();

    await userEvent.click(await person(/Nimal Perera/));
    const card = await panel("Nimal Perera");
    await userEvent.click(within(card).getByRole("button", { name: "Deactivate" }));
    const confirm = await screen.findByRole("dialog", { name: "Deactivate Nimal Perera?" });
    expect(sent("POST", "/api/v1/users/u-nimal/deactivate")).toHaveLength(0);
    await userEvent.click(within(confirm).getByRole("button", { name: "Deactivate" }));

    expect(await screen.findByText("Nimal Perera deactivated")).toBeInTheDocument();
    expect(sent("POST", "/api/v1/users/u-nimal/deactivate")).toHaveLength(1);
    expect(
      await within(await panel("Nimal Perera")).findByText(/they can't sign in/),
    ).toBeVisible();
  });

  it("offers a branch manager only their branch and the roles they may give there", async () => {
    await renderPage(galleManager);
    await userEvent.click(await person(/Nimal Perera/));
    const card = await panel("Nimal Perera");

    // Their own branch's role can change; the Kandy one is locked.
    expect(within(card).getAllByLabelText("Role")).toHaveLength(1);
    expect(within(card).getByText("Cashier · KDY01")).toBeInTheDocument();
    const where = within(card).getByLabelText("Where");
    expect(
      within(where)
        .getAllByRole("option")
        .map((o) => o.textContent),
    ).toEqual(["GAL01"]);
    const role = within(card).getByLabelText("Role");
    expect(
      within(role)
        .getAllByRole("option")
        .map((o) => o.textContent),
    ).toEqual(["Cashier"]);

    await userEvent.click(screen.getByRole("button", { name: "Add staff" }));
    const dialog = await screen.findByRole("dialog", { name: "Add staff" });
    expect(
      within(within(dialog).getByLabelText("Where"))
        .getAllByRole("option")
        .map((o) => o.textContent),
    ).toEqual(["GAL01"]);
    expect(
      screen.getByText(/You see the people who work in the branches you manage/),
    ).toBeVisible();
  });

  it("isn't for someone without user.manage", async () => {
    await renderPage(profileWith("report.view"));

    expect(
      await screen.findByRole("heading", { level: 2, name: "This page isn't for you" }),
    ).toBeInTheDocument();
    expect(server.sent).toHaveLength(0);
  });

  it("is in the menu as Staff", async () => {
    await renderPage();

    expect(await screen.findByRole("link", { name: "Staff" })).toHaveAttribute(
      "href",
      "/settings/users",
    );
  });
});

describe("A-82 staff: roles", () => {
  it("shows every role against every permission, by area", async () => {
    await renderPage();
    await userEvent.click(await screen.findByRole("tab", { name: "Roles & permissions" }));

    const table = await screen.findByRole("table");
    expect(within(table).getByRole("columnheader", { name: /Senior cashier/ })).toBeVisible();
    expect(within(table).getByRole("columnheader", { name: "Sales" })).toBeVisible();
    const row = within(table).getByRole("row", { name: /See reports/ });
    expect(within(row).getAllByLabelText("Yes")).toHaveLength(3);
    expect(within(row).getAllByLabelText("No")).toHaveLength(1);
    expect(within(table).getAllByRole("button", { name: /^Edit/ })).toHaveLength(1);
  });

  it("makes a custom role from another's permissions", async () => {
    await renderPage();
    await userEvent.click(await screen.findByRole("tab", { name: "Roles & permissions" }));
    await userEvent.click(await screen.findByRole("button", { name: "New role" }));
    const dialog = await screen.findByRole("dialog", { name: "New role" });

    await userEvent.type(within(dialog).getByLabelText("Role name"), "Supervisor");
    await userEvent.selectOptions(within(dialog).getByLabelText("Start from"), CASHIER);
    await userEvent.click(within(dialog).getByLabelText("See reports"));
    await userEvent.click(within(dialog).getByRole("button", { name: "New role" }));

    expect(await screen.findByText("Role Supervisor added")).toBeInTheDocument();
    expect(sent("POST", "/api/v1/roles")[0]?.body).toEqual({
      name: "Supervisor",
      permissions: ["sale.create", "shift.open_close", "report.view"],
    });
  });

  it("changes a custom role with the version it read", async () => {
    await renderPage();
    await userEvent.click(await screen.findByRole("tab", { name: "Roles & permissions" }));
    await userEvent.click(await screen.findByRole("button", { name: "Edit Senior cashier" }));
    const dialog = await screen.findByRole("dialog", { name: "Edit Senior cashier" });

    await userEvent.click(within(dialog).getByLabelText("Open and close shifts"));
    await userEvent.click(within(dialog).getByRole("button", { name: "Save" }));

    expect(await screen.findByText("Role Senior cashier saved")).toBeInTheDocument();
    expect(sent("PUT", `/api/v1/roles/${SENIOR}`)[0]).toMatchObject({
      ifMatch: '"1"',
      body: { name: "Senior cashier", permissions: ["sale.create", "report.view"] },
    });
  });

  it("says why a plan without custom roles refuses one", async () => {
    server.refuseRole = true;
    await renderPage();
    await userEvent.click(await screen.findByRole("tab", { name: "Roles & permissions" }));
    await userEvent.click(await screen.findByRole("button", { name: "New role" }));
    const dialog = await screen.findByRole("dialog", { name: "New role" });

    await userEvent.type(within(dialog).getByLabelText("Role name"), "Supervisor");
    await userEvent.click(within(dialog).getByRole("button", { name: "New role" }));

    expect(await within(dialog).findByText(/Not in your plan/)).toBeInTheDocument();
  });

  it("lets only someone who manages users in every branch make or change roles", async () => {
    await renderPage(galleManager);
    await userEvent.click(await screen.findByRole("tab", { name: "Roles & permissions" }));

    expect(await screen.findByRole("table")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "New role" })).toBeNull();
    expect(screen.queryByRole("button", { name: /^Edit/ })).toBeNull();
  });
});

describe("grants", () => {
  const cashier = { id: CASHIER, permissions: ["sale.create" as const] };
  const owner = { id: OWNER, permissions: ["sale.create" as const, "report.view" as const] };

  it("offers every branch only to someone who manages users in all of them", () => {
    const branches = [{ id: GALLE }, { id: KANDY }];
    expect(scopesFor(galleManager.permissions, branches)).toEqual([GALLE]);
    expect(scopesFor(ownerProfile.permissions, branches)).toEqual([ALL, GALLE, KANDY]);
  });

  it("gives a role only where they hold all its permissions", () => {
    expect(mayGive(galleManager.permissions, cashier, GALLE)).toBe(true);
    expect(mayGive(galleManager.permissions, cashier, KANDY)).toBe(false);
    expect(mayGive(galleManager.permissions, owner, GALLE)).toBe(false);
    expect(mayGive(galleManager.permissions, cashier, ALL)).toBe(false);
  });
});
