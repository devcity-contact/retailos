// A-81 Branches & registers in the DOM with the app's real routes (ADMA-06), against a fake server.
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
import { nextRegisterCode } from "./api";

const GALLE = "0193f6c2-0000-7000-8000-0000000000b3";
const KANDY = "0193f6c2-0000-7000-8000-0000000000b2";

type Row = Record<string, unknown>;

const server = vi.hoisted(() => ({
  branches: [] as Row[],
  registers: {} as Record<string, Row[]>,
  refuseRegister: false,
  sent: [] as { method: string; path: string; ifMatch: string | null; body: unknown }[],
}));

vi.mock("../auth/api", () => {
  const json = (body: unknown, status = 200) =>
    new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json" } });
  const problem = (body: object, status: number) =>
    new Response(JSON.stringify({ status, ...body }), {
      status,
      headers: { "content-type": "application/problem+json" },
    });
  const fetch = async (input: RequestInfo | URL) => {
    const request = input as Request;
    const path = new URL(request.url).pathname;
    const text = await request.text();
    const body = (text ? JSON.parse(text) : undefined) as Row | undefined;
    server.sent.push({
      method: request.method,
      path,
      ifMatch: request.headers.get("If-Match"),
      body,
    });
    const branchRegisters = /^\/api\/v1\/branches\/([^/]+)\/registers$/.exec(path)?.[1];
    const branchId = /^\/api\/v1\/branches\/([^/]+)$/.exec(path)?.[1];
    const registerId = /^\/api\/v1\/registers\/([^/]+)$/.exec(path)?.[1];
    const codeFor = /^\/api\/v1\/registers\/([^/]+)\/enrollment-codes$/.exec(path)?.[1];
    if (branchRegisters && request.method === "GET") {
      return json(server.registers[branchRegisters] ?? []);
    }
    if (branchRegisters && request.method === "POST") {
      if (server.refuseRegister) {
        return problem(
          {
            title: "Not in your plan",
            code: "PLAN-001",
            detail: "Your plan allows 2 registers in a branch.",
            requestId: "req-42",
          },
          403,
        );
      }
      const made = {
        id: `r-${Date.now()}`,
        branchId: branchRegisters,
        active: true,
        version: 0,
        ...body,
      };
      (server.registers[branchRegisters] ??= []).push(made);
      return json(made, 201);
    }
    if (branchId && request.method === "PUT") {
      const at = server.branches.findIndex((b) => b["id"] === branchId);
      const saved = {
        ...server.branches[at],
        ...body,
        version: Number(server.branches[at]?.["version"]) + 1,
      };
      server.branches[at] = saved;
      return json(saved);
    }
    if (registerId && request.method === "PUT") {
      for (const list of Object.values(server.registers)) {
        const at = list.findIndex((r) => r["id"] === registerId);
        if (at < 0) continue;
        // As the server does: a name left out is cleared.
        list[at] = {
          ...list[at],
          name: body?.["name"],
          ...body,
          version: Number(list[at]?.["version"]) + 1,
        };
        return json(list[at]);
      }
    }
    if (codeFor) {
      return json(
        { registerId: codeFor, code: "K7QM-3XZP-9WTB", expiresAt: "2026-12-27T10:15:00Z" },
        201,
      );
    }
    switch (`${request.method} ${path}`) {
      case "GET /api/v1/branches":
        return json(server.branches);
      case "POST /api/v1/branches": {
        const made = { id: "b-new", version: 0, timeZone: "Asia/Colombo", ...body };
        server.branches.push(made);
        return json(made, 201);
      }
      case "GET /api/v1/tenant/plan":
        return json({
          plan: "STARTER",
          status: "ACTIVE",
          limits: { branches: { allowed: 5, used: server.branches.length } },
          registersPerBranch: 3,
        });
      default:
        return new Response("not found", { status: 404 });
    }
  };
  const api = createApiClient({ baseUrl: "https://api.example.lk", fetch });
  return { api, publicApi: api, API_URL: "https://api.example.lk" };
});

beforeEach(() => {
  server.branches = [
    {
      id: GALLE,
      code: "GAL01",
      name: "Galle Fort",
      address: "12 Church Street, Galle",
      phone: "0912234567",
      version: 3,
    },
    { id: KANDY, code: "KDY01", name: "Kandy", address: "", phone: "", version: 0 },
  ];
  server.registers = {
    [GALLE]: [
      { id: "r-1", branchId: GALLE, code: "R01", name: "Front counter", active: true, version: 2 },
      { id: "r-2", branchId: GALLE, code: "R02", active: false, version: 4 },
    ],
    [KANDY]: [],
  };
  server.refuseRegister = false;
  server.sent = [];
});

async function renderPage(profile: Profile = ownerProfile) {
  const auth = fakeAuth({ status: "signedIn", profile });
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const router = createRouter({
    routeTree,
    context: { queryClient, auth },
    history: createMemoryHistory({ initialEntries: ["/settings/branches"] }),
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

const registersCard = () => screen.findByRole("region", { name: "Registers" });

/** A branch manager: device.manage in Galle only, nothing shop-wide. */
const galleManager: Profile = {
  ...sampleProfile,
  permissions: [{ permission: "device.manage", allBranches: false, branchIds: [GALLE] }],
};

describe("A-81 branches and registers", () => {
  it("lists the branches with their registers and the plan's room, the first one open", async () => {
    await renderPage();

    const first = await screen.findByRole("button", { name: /GAL01 · Galle Fort/ });
    expect(first).toHaveAttribute("aria-pressed", "true");
    expect(await within(first).findByText("1 register")).toBeInTheDocument();
    expect(
      await screen.findByText("Starter plan: 2 of 5 branches · up to 3 registers per branch"),
    ).toBeInTheDocument();
    expect(screen.getByLabelText("Name")).toHaveValue("Galle Fort");
    expect(await within(await registersCard()).findByText("GAL01-R01")).toBeInTheDocument();
    expect(within(await registersCard()).getByText("Front counter")).toBeInTheDocument();
    expect(within(await registersCard()).getByText("Off")).toBeInTheDocument();

    await userEvent.click(screen.getByRole("button", { name: /KDY01 · Kandy/ }));
    expect(await screen.findByText(/No registers yet/)).toBeInTheDocument();
    expect(screen.getByLabelText("Name")).toHaveValue("Kandy");
  });

  it("saves a branch with the version it read; its code can't change", async () => {
    await renderPage();
    const phone = await screen.findByLabelText("Phone");

    await userEvent.clear(phone);
    await userEvent.type(phone, "0914445566");
    await userEvent.click(screen.getByRole("button", { name: "Save branch" }));

    expect(await screen.findByText("Branch saved")).toBeInTheDocument();
    expect(sent("PUT", `/api/v1/branches/${GALLE}`)[0]).toMatchObject({
      ifMatch: '"3"',
      body: { name: "Galle Fort", address: "12 Church Street, Galle", phone: "0914445566" },
    });
    expect(screen.queryByLabelText("Branch code")).toBeNull();
    await waitFor(() => expect(screen.getByRole("button", { name: "Save branch" })).toBeDisabled());
  });

  it("adds a branch, in capitals, and opens it", async () => {
    await renderPage();
    await userEvent.click(await screen.findByRole("button", { name: "Add a branch" }));
    const dialog = await screen.findByRole("dialog", { name: "Add a branch" });

    await userEvent.type(within(dialog).getByLabelText("Branch code"), "neg01");
    await userEvent.type(within(dialog).getByLabelText("Name"), "Negombo");
    await userEvent.click(within(dialog).getByRole("button", { name: "Add a branch" }));

    expect(await screen.findByText("Branch NEG01 added")).toBeInTheDocument();
    expect(sent("POST", "/api/v1/branches")[0]?.body).toEqual({
      code: "NEG01",
      name: "Negombo",
      address: "",
      phone: "",
    });
    expect(await screen.findByRole("button", { name: /NEG01 · Negombo/ })).toHaveAttribute(
      "aria-pressed",
      "true",
    );
  });

  it("checks a branch code's shape before sending", async () => {
    await renderPage();
    await userEvent.click(await screen.findByRole("button", { name: "Add a branch" }));
    const dialog = await screen.findByRole("dialog", { name: "Add a branch" });

    await userEvent.type(within(dialog).getByLabelText("Branch code"), "NEG-01");
    await userEvent.type(within(dialog).getByLabelText("Name"), "Negombo");
    await userEvent.click(within(dialog).getByRole("button", { name: "Add a branch" }));

    expect(await within(dialog).findByText("Use 2 to 12 capital letters and digits")).toBeVisible();
    expect(sent("POST", "/api/v1/branches")).toHaveLength(0);
  });

  it("adds a register with the next free code, then shows its one-time enrollment code", async () => {
    await renderPage();
    await userEvent.click(await screen.findByRole("button", { name: "Add a register" }));
    const dialog = await screen.findByRole("dialog", { name: "Add a register" });
    expect(within(dialog).getByLabelText("Register code")).toHaveValue("R03");

    await userEvent.type(within(dialog).getByLabelText("Name (optional)"), "Pharmacy counter");
    await userEvent.click(within(dialog).getByRole("button", { name: "Add a register" }));

    const enroll = await screen.findByRole("dialog", { name: "Enroll a device" });
    expect(within(enroll).getByText("GAL01-R03")).toBeInTheDocument();
    expect(within(enroll).getByText("K7QM-3XZP-9WTB")).toBeInTheDocument();
    expect(
      within(enroll).getByRole("img", { name: "QR code of the enrollment code" }),
    ).toBeInTheDocument();
    expect(sent("POST", `/api/v1/branches/${GALLE}/registers`)[0]?.body).toEqual({
      code: "R03",
      name: "Pharmacy counter",
    });

    await userEvent.click(within(enroll).getByRole("button", { name: "Done" }));
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
    expect(await within(await registersCard()).findByText("GAL01-R03")).toBeInTheDocument();
  });

  it("says why the plan refuses another register, with the reference", async () => {
    server.refuseRegister = true;
    await renderPage();
    await userEvent.click(await screen.findByRole("button", { name: "Add a register" }));
    const dialog = await screen.findByRole("dialog", { name: "Add a register" });

    await userEvent.click(within(dialog).getByRole("button", { name: "Add a register" }));

    expect(await within(dialog).findByText(/Not in your plan/)).toBeInTheDocument();
    expect(within(dialog).getByText("Reference: req-42")).toBeInTheDocument();
  });

  it("makes a new enrollment code for an active register", async () => {
    await renderPage();
    await userEvent.click(
      await within(await registersCard()).findByRole("button", { name: "Enrollment code" }),
    );

    expect(await screen.findByRole("dialog", { name: "Enroll a device" })).toBeInTheDocument();
    expect(sent("POST", "/api/v1/registers/r-1/enrollment-codes")).toHaveLength(1);
  });

  it("asks before turning a register off, and keeps its name", async () => {
    await renderPage();
    await userEvent.click(
      await within(await registersCard()).findByRole("button", { name: "Turn off GAL01-R01" }),
    );
    const confirm = await screen.findByRole("dialog", { name: "Turn off GAL01-R01?" });
    expect(sent("PUT", "/api/v1/registers/r-1")).toHaveLength(0);

    await userEvent.click(within(confirm).getByRole("button", { name: "Turn off" }));

    await waitFor(() => expect(sent("PUT", "/api/v1/registers/r-1")).toHaveLength(1));
    expect(sent("PUT", "/api/v1/registers/r-1")[0]).toMatchObject({
      ifMatch: '"2"',
      body: { active: false, name: "Front counter" },
    });
  });

  it("renames a register and turns one back on", async () => {
    await renderPage();
    await userEvent.click(
      await within(await registersCard()).findByRole("button", { name: "Rename GAL01-R01" }),
    );
    const dialog = await screen.findByRole("dialog", { name: "Rename GAL01-R01" });
    const name = within(dialog).getByLabelText("Name (optional)");
    await userEvent.clear(name);
    await userEvent.type(name, "Main till");
    await userEvent.click(within(dialog).getByRole("button", { name: "Save" }));

    await waitFor(() => expect(sent("PUT", "/api/v1/registers/r-1")).toHaveLength(1));
    expect(sent("PUT", "/api/v1/registers/r-1")[0]?.body).toEqual({
      active: true,
      name: "Main till",
    });

    await userEvent.click(within(await registersCard()).getByRole("button", { name: "Turn on" }));
    await waitFor(() => expect(sent("PUT", "/api/v1/registers/r-2")).toHaveLength(1));
    expect(sent("PUT", "/api/v1/registers/r-2")[0]).toMatchObject({
      ifMatch: '"4"',
      body: { active: true },
    });
  });

  it("lets a branch manager run its registers but not change the branch", async () => {
    await renderPage(galleManager);

    expect(await within(await registersCard()).findByText("GAL01-R01")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Add a register" })).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Add a branch" })).toBeNull();
    expect(screen.queryByRole("button", { name: "Save branch" })).toBeNull();
    expect(screen.getByText(/Only someone who may change the shop's settings/)).toBeInTheDocument();
  });

  it("shows registers without actions to someone who can't manage that branch's devices", async () => {
    await renderPage(profileWith("tenant.settings"));

    expect(await within(await registersCard()).findByText("GAL01-R01")).toBeInTheDocument();
    expect(within(await registersCard()).queryByRole("button")).toBeNull();
    expect(screen.getByRole("button", { name: "Save branch" })).toBeInTheDocument();
  });

  it("isn't for someone with neither permission", async () => {
    await renderPage(profileWith("user.manage"));

    expect(
      await screen.findByRole("heading", { level: 2, name: "This page isn't for you" }),
    ).toBeInTheDocument();
    expect(screen.getByText("tenant.settings")).toBeInTheDocument();
    expect(screen.getByText("device.manage")).toBeInTheDocument();
    expect(server.sent).toHaveLength(0);
  });

  it("is in the menu for an owner", async () => {
    await renderPage();

    expect(await screen.findByRole("link", { name: "Branches" })).toHaveAttribute(
      "href",
      "/settings/branches",
    );
  });
});

describe("nextRegisterCode", () => {
  it("takes the first free R-number", () => {
    expect(nextRegisterCode([])).toBe("R01");
    expect(nextRegisterCode([{ code: "R01" }, { code: "R03" }])).toBe("R02");
  });
});
