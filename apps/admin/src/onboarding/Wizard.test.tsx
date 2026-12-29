// The onboarding wizard in the DOM with the app's real routes (ADMA-03, A-05), against a fake server
// that keeps the shop's state: every step saves through its own endpoint, then records itself.
import { createApiClient } from "@retailos/api-client";
import { ToastProvider } from "@retailos/ui";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { createMemoryHistory, createRouter, RouterProvider } from "@tanstack/react-router";
import { render, screen, waitFor, within } from "@testing-library/react";
import { userEvent } from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { AuthContext } from "../auth/AuthProvider";
import { fakeAuth, profileWith } from "../auth/testing";
import { routeTree } from "../routeTree.gen";
import { sampleSession, SessionContext } from "../session";
import { RouteError } from "../shell/RouteError";

const STEPS = ["BUSINESS", "TAX", "BRANCH", "REGISTER", "PRODUCTS", "STAFF"];

/** The fake shop: what the wizard reads and changes, and every request it was sent. */
const shop = vi.hoisted(() => ({
  status: {} as Record<string, string>,
  tenant: {} as Record<string, unknown>,
  branch: {} as Record<string, unknown>,
  registers: [] as Record<string, unknown>[],
  forbidden: false,
  sent: [] as { method: string; path: string; ifMatch: string | null; body: unknown }[],
}));

function progress() {
  const steps = STEPS.map((step) => ({ step, status: shop.status[step] ?? "PENDING" }));
  const next = steps.find((s) => s.status === "PENDING")?.step;
  return { steps, next, finished: !next };
}

vi.mock("../auth/api", () => {
  const ok = (body: unknown, status = 200) =>
    new Response(body === undefined ? null : JSON.stringify(body), {
      status,
      headers: { "content-type": "application/json" },
    });
  const fetch = async (input: RequestInfo | URL) => {
    const request = input as Request;
    const path = new URL(request.url).pathname;
    const text = await request.text();
    const body: unknown = text ? JSON.parse(text) : undefined;
    shop.sent.push({
      method: request.method,
      path,
      ifMatch: request.headers.get("If-Match"),
      body,
    });
    const key = `${request.method} ${path}`;
    if (path === "/api/v1/onboarding" && shop.forbidden) {
      return new Response(
        JSON.stringify({ title: "Permission denied", status: 403, code: "AUTH-003" }),
        {
          status: 403,
          headers: { "content-type": "application/problem+json" },
        },
      );
    }
    if (key === "GET /api/v1/onboarding") return ok(progress());
    const step = /^PUT \/api\/v1\/onboarding\/(\w+)$/.exec(key);
    if (step?.[1]) {
      shop.status[step[1]] = (body as { status: string }).status;
      return ok(progress());
    }
    switch (key) {
      case "GET /api/v1/tenant":
        return ok(shop.tenant);
      case "PUT /api/v1/tenant":
        shop.tenant = {
          ...shop.tenant,
          ...(body as object),
          version: Number(shop.tenant["version"]) + 1,
        };
        return ok(shop.tenant);
      case "PUT /api/v1/tenant/modules/PHARMACY":
        shop.tenant["enabledModules"] = (body as { enabled: boolean }).enabled ? ["PHARMACY"] : [];
        return ok({ key: "PHARMACY", enabled: (body as { enabled: boolean }).enabled });
      case "GET /api/v1/branches":
        return ok([shop.branch]);
      case "PUT /api/v1/branches/b-1":
        shop.branch = { ...shop.branch, ...(body as object), version: 1 };
        return ok(shop.branch);
      case "GET /api/v1/branches/b-1/registers":
        return ok(shop.registers);
      case "POST /api/v1/branches/b-1/registers": {
        const register = {
          id: "r-1",
          branchId: "b-1",
          active: true,
          version: 0,
          ...(body as object),
        };
        shop.registers.push(register);
        return ok(register, 201);
      }
      case "POST /api/v1/registers/r-1/enrollment-codes":
        return ok(
          { registerId: "r-1", code: "K7QM-3XZP-9WTB", expiresAt: "2030-01-01T10:15:00Z" },
          201,
        );
      case "GET /api/v1/roles":
        return ok([
          { id: "role-owner", name: "Owner", builtIn: true },
          { id: "role-manager", name: "Manager", builtIn: true },
          { id: "role-cashier", name: "Cashier", builtIn: true },
        ]);
      case "POST /api/v1/users":
        return ok({ id: "u-2", fullName: (body as { fullName: string }).fullName }, 201);
      default:
        return new Response("not found", { status: 404 });
    }
  };
  const api = createApiClient({ baseUrl: "https://api.example.lk", fetch });
  return { api, publicApi: api, API_URL: "https://api.example.lk" };
});

beforeEach(() => {
  shop.status = {};
  shop.tenant = { name: "Galle Fort Books", enabledModules: [], version: 3 };
  shop.branch = { id: "b-1", code: "GAL01", name: "Galle Fort", version: 0 };
  shop.registers = [];
  shop.forbidden = false;
  shop.sent = [];
});

async function renderAt(path: string, auth = fakeAuth()) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const router = createRouter({
    routeTree,
    context: { queryClient, auth },
    history: createMemoryHistory({ initialEntries: [path] }),
    defaultErrorComponent: RouteError,
  });
  render(
    <SessionContext value={sampleSession}>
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
  return router;
}

const sentTo = (method: string, path: string) =>
  shop.sent.filter((r) => r.method === method && r.path === path);

const press = (name: string) => userEvent.click(screen.getByRole("button", { name }));

describe("A-05 onboarding wizard", () => {
  it("walks a new shop through every step, each saved where it belongs", async () => {
    await renderAt("/onboarding");

    // 1. Business: the name from sign-up, a phone, and a pharmacy.
    await screen.findByRole("heading", { name: "Tell us about the business" });
    await userEvent.type(screen.getByLabelText("Phone (optional)"), "0912234567");
    await userEvent.click(screen.getByRole("radio", { name: /Pharmacy/ }));
    await press("Continue");

    // 2. VAT: a number in the wrong shape is caught, then a good one.
    await screen.findByRole("heading", { name: "VAT" });
    expect(sentTo("PUT", "/api/v1/tenant")[0]).toMatchObject({
      ifMatch: '"3"',
      body: { name: "Galle Fort Books", phone: "0912234567" },
    });
    expect(sentTo("PUT", "/api/v1/tenant/modules/PHARMACY")[0]?.body).toEqual({ enabled: true });
    await userEvent.click(screen.getByRole("radio", { name: "Yes" }));
    await userEvent.type(screen.getByLabelText("VAT registration number"), "1141288907000");
    await press("Continue");
    expect(await screen.findByText(/Nine digits, a dash/)).toBeInTheDocument();
    await userEvent.clear(screen.getByLabelText("VAT registration number"));
    await userEvent.type(screen.getByLabelText("VAT registration number"), "114128890-7000");
    await press("Continue");

    // 3. First branch: its code shown, fixed.
    await screen.findByRole("heading", { name: "Your first branch" });
    expect(sentTo("PUT", "/api/v1/tenant").at(-1)).toMatchObject({
      ifMatch: '"4"',
      body: { vatNumber: "114128890-7000", phone: "0912234567" },
    });
    expect(screen.getByText("GAL01")).toBeInTheDocument();
    await userEvent.type(screen.getByLabelText("Address (optional)"), "12 Church Street, Galle");
    await press("Continue");

    // 4. First register, then its one-time enrollment code.
    await screen.findByRole("heading", { name: "Your first register" });
    expect(sentTo("PUT", "/api/v1/branches/b-1")[0]).toMatchObject({
      ifMatch: '"0"',
      body: { name: "Galle Fort", address: "12 Church Street, Galle" },
    });
    expect(screen.getByLabelText("Register code")).toHaveValue("R01");
    await press("Add the register");
    expect(await screen.findByText("K7QM-3XZP-9WTB")).toBeInTheDocument();
    expect(screen.getByText(/Register GAL01-R01 is ready/)).toBeInTheDocument();
    await press("Continue");

    // 5. Products: later, for now.
    await screen.findByRole("heading", { name: "Products" });
    await press("Continue");

    // 6. Staff: one invitation, as a manager by default.
    await screen.findByRole("heading", { name: "Invite your staff" });
    expect(screen.getByLabelText("Role")).toHaveValue("role-manager");
    expect(
      within(screen.getByLabelText("Role")).queryByRole("option", { name: "Owner" }),
    ).toBeNull();
    await userEvent.type(screen.getByLabelText("Full name"), "Kasun Perera");
    await userEvent.type(screen.getByLabelText("Work e-mail"), "kasun@example.lk");
    await press("Send invitation");

    expect(await screen.findByRole("heading", { name: "Your shop is set up" })).toBeInTheDocument();
    expect(sentTo("POST", "/api/v1/users")[0]?.body).toEqual({
      fullName: "Kasun Perera",
      email: "kasun@example.lk",
      language: "en",
      roles: [{ roleId: "role-manager" }],
    });
    expect(shop.status).toEqual({
      BUSINESS: "DONE",
      TAX: "DONE",
      BRANCH: "DONE",
      REGISTER: "DONE",
      PRODUCTS: "SKIPPED",
      STAFF: "DONE",
    });
    expect(screen.getByText(/Left for later:/)).toHaveTextContent("Products");
  });

  it("opens at the next pending step, and earlier ones can be opened again", async () => {
    shop.status = { BUSINESS: "DONE", TAX: "DONE" };
    await renderAt("/onboarding");

    expect(await screen.findByRole("heading", { name: "Your first branch" })).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: /^VAT/ }));
    expect(await screen.findByRole("heading", { name: "VAT", level: 2 })).toBeInTheDocument();
  });

  it("lets a step be skipped", async () => {
    shop.status = { BUSINESS: "DONE", TAX: "DONE", BRANCH: "DONE" };
    await renderAt("/onboarding");

    await screen.findByRole("heading", { name: "Your first register" });
    await press("Skip for now");

    await screen.findByRole("heading", { name: "Products" });
    expect(shop.status["REGISTER"]).toBe("SKIPPED");
    expect(sentTo("POST", "/api/v1/branches/b-1/registers")).toHaveLength(0);
  });

  it("doesn't say Required when you leave the staff form for Skip, only on Send", async () => {
    shop.status = {
      BUSINESS: "DONE",
      TAX: "DONE",
      BRANCH: "DONE",
      REGISTER: "DONE",
      PRODUCTS: "SKIPPED",
    };
    await renderAt("/onboarding");

    await screen.findByRole("heading", { name: "Invite your staff" });
    expect(screen.getByLabelText("Full name")).toHaveFocus();
    // Leaving the empty name, as a click on Skip for now does, shows nothing that moves the button.
    await userEvent.tab();
    expect(screen.queryByText("Required")).not.toBeInTheDocument();

    await press("Send invitation");
    expect(await screen.findAllByText("Required")).not.toHaveLength(0);
    expect(sentTo("POST", "/api/v1/users")).toHaveLength(0);

    await press("Skip for now");
    await screen.findByRole("heading", { name: "Your shop is set up" });
    expect(shop.status["STAFF"]).toBe("SKIPPED");
  });

  it("isn't for someone whose role can't change the shop's settings (ADMA-04)", async () => {
    await renderAt(
      "/onboarding",
      fakeAuth({ status: "signedIn", profile: profileWith("user.manage") }),
    );

    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent("This page isn't for you");
    expect(screen.getByText("tenant.settings")).toBeInTheDocument();
    expect(shop.sent).toHaveLength(0);
  });

  it("tells someone the server refuses that it isn't theirs", async () => {
    shop.forbidden = true;
    await renderAt("/onboarding");

    expect(await screen.findByRole("alert")).toHaveTextContent(
      /someone who may change its settings/,
    );
  });
});

describe("the dashboard's reminder", () => {
  it("shows until setup is finished", async () => {
    shop.status = { BUSINESS: "DONE", TAX: "SKIPPED" };
    const router = await renderAt("/");

    expect(await screen.findByText("2 of 6 steps done.")).toBeInTheDocument();
    await userEvent.click(screen.getByRole("link", { name: "Continue setup" }));
    await waitFor(() => expect(router.state.location.pathname).toBe("/onboarding"));
  });

  it("is gone once every step is done or skipped", async () => {
    shop.status = Object.fromEntries(STEPS.map((step) => [step, "DONE"]));
    await renderAt("/");

    await screen.findByText(/Today's sales/);
    expect(screen.queryByText("Finish setting up your shop")).toBeNull();
  });
});
