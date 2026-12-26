// A-80 Business profile in the DOM with the app's real routes (ADMA-05), against a fake server.
import { createApiClient } from "@retailos/api-client";
import { ToastProvider } from "@retailos/ui";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { createMemoryHistory, createRouter, RouterProvider } from "@tanstack/react-router";
import { render, screen, waitFor } from "@testing-library/react";
import { userEvent } from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { AuthContext } from "../auth/AuthProvider";
import { fakeAuth, ownerProfile, profileWith } from "../auth/testing";
import { routeTree } from "../routeTree.gen";
import { sampleSession, SessionContext, sessionWith, type Session } from "../session";
import { RouteError } from "../shell/RouteError";

const server = vi.hoisted(() => ({
  tenant: {} as Record<string, unknown>,
  plan: {} as Record<string, unknown>,
  moduleRefusal: false,
  sent: [] as {
    method: string;
    path: string;
    ifMatch: string | null;
    type: string | null;
    body: unknown;
  }[],
}));

vi.mock("../auth/api", () => {
  const json = (body: unknown, status = 200) =>
    new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json" } });
  const fetch = async (input: RequestInfo | URL) => {
    const request = input as Request;
    const path = new URL(request.url).pathname;
    const type = request.headers.get("content-type");
    const body: unknown = type?.startsWith("multipart/")
      ? await request.formData()
      : await request.text().then((text) => (text ? JSON.parse(text) : undefined));
    server.sent.push({
      method: request.method,
      path,
      ifMatch: request.headers.get("If-Match"),
      type,
      body,
    });
    switch (`${request.method} ${path}`) {
      case "GET /api/v1/tenant":
        return json(server.tenant);
      case "PUT /api/v1/tenant":
        server.tenant = {
          ...server.tenant,
          ...(body as object),
          version: Number(server.tenant["version"]) + 1,
        };
        return json(server.tenant);
      case "GET /api/v1/tenant/plan":
        return json(server.plan);
      case "POST /api/v1/tenant/logo":
        server.tenant = { ...server.tenant, logoUrl: "/api/v1/tenant/logo?v=2" };
        return json({ logoUrl: "/api/v1/tenant/logo?v=2", contentType: "image/png", sizeBytes: 3 });
      case "GET /api/v1/tenant/logo":
        return new Response(new Blob(["png"], { type: "image/png" }), {
          headers: { "content-type": "image/png" },
        });
      case "PUT /api/v1/tenant/modules/PHARMACY":
        if (server.moduleRefusal) {
          return new Response(
            JSON.stringify({
              title: "Not in your plan",
              status: 403,
              code: "PLAN-001",
              detail: "Industry modules aren't in the Lite plan.",
            }),
            { status: 403, headers: { "content-type": "application/problem+json" } },
          );
        }
        server.tenant["enabledModules"] = (body as { enabled: boolean }).enabled
          ? ["PHARMACY"]
          : [];
        return json({ key: "PHARMACY", enabled: (body as { enabled: boolean }).enabled });
      default:
        return new Response("not found", { status: 404 });
    }
  };
  const api = createApiClient({ baseUrl: "https://api.example.lk", fetch });
  return { api, publicApi: api, API_URL: "https://api.example.lk" };
});

beforeEach(() => {
  server.tenant = {
    name: "Galle Fort Books",
    address: "12 Church Street, Galle",
    phone: "0912234567",
    vatNumber: "",
    timeZone: "Asia/Colombo",
    enabledModules: [],
    version: 5,
  };
  server.plan = {
    plan: "LITE",
    effectivePlan: "BUSINESS",
    status: "TRIAL",
    trialEndsOn: "2027-01-20",
    limits: {
      branches: { allowed: 1, used: 1 },
      registers: { allowed: 2, used: 1 },
      users: { allowed: 5, used: 2 },
      products: {},
    },
  };
  server.moduleRefusal = false;
  server.sent = [];
  globalThis.URL.createObjectURL ??= () => "blob:logo";
  globalThis.URL.revokeObjectURL ??= () => undefined;
});

async function renderPage({
  auth = fakeAuth(),
  session = sampleSession,
}: { auth?: ReturnType<typeof fakeAuth>; session?: Session } = {}) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const router = createRouter({
    routeTree,
    context: { queryClient, auth },
    history: createMemoryHistory({ initialEntries: ["/settings/business"] }),
    defaultErrorComponent: RouteError,
  });
  render(
    <SessionContext value={session}>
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

const sent = (method: string, path: string) =>
  server.sent.filter((r) => r.method === method && r.path === path);

describe("A-80 business profile", () => {
  it("saves the company details with the version it read", async () => {
    await renderPage();
    const vat = await screen.findByLabelText("VAT registration number");

    await userEvent.type(vat, "114128890-7000");
    await userEvent.click(screen.getByRole("button", { name: "Save" }));

    expect(await screen.findByText("Business profile saved")).toBeInTheDocument();
    expect(sent("PUT", "/api/v1/tenant")[0]).toMatchObject({
      ifMatch: '"5"',
      body: {
        name: "Galle Fort Books",
        address: "12 Church Street, Galle",
        phone: "0912234567",
        vatNumber: "114128890-7000",
      },
    });
    expect(screen.getByRole("button", { name: "Save" })).toBeDisabled();
  });

  it("checks a VAT number's shape before sending", async () => {
    await renderPage();

    await userEvent.type(await screen.findByLabelText("VAT registration number"), "1141288907000");
    await userEvent.click(screen.getByRole("button", { name: "Save" }));

    expect(await screen.findByText(/Nine digits, a dash, then four digits/)).toBeInTheDocument();
    expect(sent("PUT", "/api/v1/tenant")).toHaveLength(0);
  });

  it("shows the plan, its trial, and what is used of what it allows", async () => {
    await renderPage();

    expect(await screen.findByText("Lite")).toBeInTheDocument();
    expect(
      screen.getByText(/^Free trial with Business features until .*2027$/),
    ).toBeInTheDocument();
    expect(screen.getByText("1 of 1")).toBeInTheDocument();
    expect(screen.getByText("2 of 5")).toBeInTheDocument();
    expect(screen.getByText("No limit")).toBeInTheDocument();
    expect(screen.getByText(/reached what your plan allows/)).toBeInTheDocument();
  });

  it("uploads a logo as a file, and refuses one that isn't PNG or JPG", async () => {
    await renderPage();
    expect(await screen.findByText("No logo")).toBeInTheDocument();
    const input = screen.getByLabelText("Choose a logo file");

    await userEvent.upload(input, new File(["gif"], "logo.gif", { type: "image/gif" }), {
      applyAccept: false,
    });
    expect(screen.getByRole("alert")).toHaveTextContent("Use a PNG or JPG file.");

    await userEvent.upload(input, new File(["png"], "logo.png", { type: "image/png" }));

    expect(await screen.findByText("Logo saved")).toBeInTheDocument();
    const upload = sent("POST", "/api/v1/tenant/logo")[0];
    expect(upload?.type).toMatch(/^multipart\/form-data; boundary=/);
    expect((upload?.body as FormData).get("file")).toBeInstanceOf(File);
    expect(await screen.findByRole("img", { name: "The business logo" })).toBeInTheDocument();
  });

  it("turns an industry module on, and says why when the plan refuses it", async () => {
    await renderPage();
    const pharmacy = await screen.findByRole("switch", { name: /Pharmacy/ });

    await userEvent.click(pharmacy);
    await waitFor(() => expect(sent("PUT", "/api/v1/tenant/modules/PHARMACY")).toHaveLength(1));
    expect(sent("PUT", "/api/v1/tenant/modules/PHARMACY")[0]?.body).toEqual({ enabled: true });
    await waitFor(() => expect(screen.getByRole("switch", { name: /Pharmacy/ })).toBeChecked());

    server.moduleRefusal = true;
    await userEvent.click(screen.getByRole("switch", { name: /Pharmacy/ }));
    expect(await screen.findByRole("alert")).toHaveTextContent("Not in your plan");
  });

  it("lets only someone with tenant.modules switch modules", async () => {
    await renderPage({ session: sessionWith("tenant.settings") });

    expect(await screen.findByRole("switch", { name: /Pharmacy/ })).toBeDisabled();
    expect(screen.getByText("Only the shop's owner can change these.")).toBeInTheDocument();
  });

  it("isn't for someone without tenant.settings in every branch", async () => {
    await renderPage({
      auth: fakeAuth({ status: "signedIn", profile: profileWith("user.manage") }),
    });

    expect(
      await screen.findByRole("heading", { level: 2, name: "This page isn't for you" }),
    ).toBeInTheDocument();
    expect(server.sent).toHaveLength(0);
  });

  it("is in the menu for an owner", async () => {
    await renderPage({ auth: fakeAuth({ status: "signedIn", profile: ownerProfile }) });

    expect(await screen.findByRole("link", { name: "Business" })).toHaveAttribute(
      "href",
      "/settings/business",
    );
  });
});
