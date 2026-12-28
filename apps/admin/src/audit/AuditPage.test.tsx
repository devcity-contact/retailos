// A-87 Audit log in the DOM with the app's real routes (ADMA-10), against a fake server.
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
import { changes, startOf } from "./api";

const GALLE = "0193f6c2-0000-7000-8000-0000000000b3";
const KAMALA = "0193f6c2-0000-7000-8000-00000000ka01";
const DEVICE = "0193f6c2-0000-7000-8000-00000000de01";

type Row = Record<string, unknown>;

const server = vi.hoisted(() => ({
  entries: [] as Row[],
  refused: false,
  pages: false,
  sent: [] as { path: string; query: URLSearchParams }[],
}));

vi.mock("../auth/api", () => {
  const json = (body: unknown, status = 200) =>
    new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json" } });
  const fetch = async (input: RequestInfo | URL) => {
    const request = input as Request;
    const url = new URL(request.url);
    server.sent.push({ path: url.pathname, query: url.searchParams });
    switch (url.pathname) {
      case "/api/v1/audit":
        if (server.refused) {
          return new Response(
            JSON.stringify({
              title: "Not in your plan",
              status: 403,
              code: "PLAN-001",
              detail: "The audit log viewer starts at the Business plan.",
              requestId: "req-7",
            }),
            { status: 403, headers: { "content-type": "application/problem+json" } },
          );
        }
        if (server.pages && !url.searchParams.get("cursor")) {
          return json({ items: server.entries.slice(0, 2), last: false, nextCursor: "c-2" });
        }
        return json({ items: server.pages ? server.entries.slice(2) : server.entries, last: true });
      case "/api/v1/users":
        return json({
          items: [
            { id: sampleProfile.id, fullName: "Sachini Kumari" },
            { id: KAMALA, fullName: "Kamala Silva" },
          ],
          last: true,
        });
      case "/api/v1/devices":
        return json([{ id: DEVICE, branchId: GALLE, registerCode: "R01" }]);
      case "/api/v1/branches":
        return json([{ id: GALLE, code: "GAL01", name: "Galle Fort", version: 0 }]);
      default:
        return new Response("not found", { status: 404 });
    }
  };
  const api = createApiClient({ baseUrl: "https://api.example.lk", fetch });
  return { api, publicApi: api, API_URL: "https://api.example.lk" };
});

beforeEach(() => {
  server.entries = [
    {
      seq: 41,
      action: "branch.changed",
      actorId: sampleProfile.id,
      entity: "branch",
      entityId: GALLE,
      before: { code: "GAL01", name: "Galle" },
      after: { code: "GAL01", name: "Galle Fort" },
      occurredAt: "2026-12-27T04:30:00Z",
      recordedAt: "2026-12-27T04:30:01Z",
    },
    {
      seq: 40,
      action: "device.locked",
      actorId: KAMALA,
      entity: "device",
      entityId: DEVICE,
      reason: "Tablet stolen",
      occurredAt: "2026-12-27T03:00:00Z",
      recordedAt: "2026-12-27T03:00:00Z",
    },
    {
      seq: 39,
      action: "pin.failed",
      deviceId: DEVICE,
      entity: "app_user",
      occurredAt: "2026-12-26T10:00:00Z",
      recordedAt: "2026-12-26T10:05:00Z",
    },
    {
      seq: 38,
      action: "stock.recounted",
      entity: "batch",
      occurredAt: "2026-12-26T09:00:00Z",
      recordedAt: "2026-12-26T09:00:00Z",
    },
  ];
  server.refused = false;
  server.pages = false;
  server.sent = [];
});

async function renderPage(profile: Profile = ownerProfile) {
  const auth = fakeAuth({ status: "signedIn", profile });
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const router = createRouter({
    routeTree,
    context: { queryClient, auth },
    history: createMemoryHistory({ initialEntries: ["/settings/audit"] }),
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

const auditCalls = () => server.sent.filter((r) => r.path === "/api/v1/audit");
const entry = (name: RegExp) => screen.findByRole("button", { name });

describe("A-87 audit log", () => {
  it("shows who did what, newest first, with names where it may read them", async () => {
    await renderPage();

    expect(await entry(/You.*Branch changed/)).toBeInTheDocument();
    expect(await entry(/Kamala Silva.*Device locked.*Reason: Tablet stolen/)).toBeInTheDocument();
    expect(await entry(/GAL01-R01.*Wrong PIN/)).toBeInTheDocument();
    expect(await entry(/System.*stock\.recounted/)).toBeInTheDocument();
    const query = auditCalls()[0]?.query;
    expect(query?.get("sort")).toBe("-recordedAt");
    expect(query?.get("limit")).toBe("50");
    expect(query?.get("from")).toBe(startOf("7d"));
  });

  it("opens an entry to show each value before and after", async () => {
    await renderPage();
    const branch = await entry(/Branch changed/);

    await userEvent.click(branch);

    expect(branch).toHaveAttribute("aria-expanded", "true");
    const details = document.getElementById(branch.getAttribute("aria-controls") ?? "");
    const row = within(details as HTMLElement).getByRole("row", { name: /name/ });
    expect(row).toHaveTextContent("Galle");
    expect(row).toHaveTextContent("Galle Fort");
    expect(within(details as HTMLElement).queryByRole("row", { name: /code/ })).toBeNull();
    expect(details).toHaveTextContent("41");
  });

  it("asks the server for one area, one person, or everything", async () => {
    await renderPage();
    await entry(/Branch changed/);

    await userEvent.selectOptions(screen.getByLabelText("Area"), "device");
    await waitFor(() => expect(auditCalls().at(-1)?.query.get("entity")).toBe("device"));

    await userEvent.selectOptions(screen.getByLabelText("Who"), "Kamala Silva");
    await waitFor(() => expect(auditCalls().at(-1)?.query.get("actorId")).toBe(KAMALA));

    await userEvent.selectOptions(screen.getByLabelText("Period"), "all");
    await waitFor(() => expect(auditCalls().at(-1)?.query.has("from")).toBe(false));
  });

  it("loads more on request", async () => {
    server.pages = true;
    await renderPage();
    await entry(/Branch changed/);
    expect(screen.queryByRole("button", { name: /Wrong PIN/ })).toBeNull();

    await userEvent.click(screen.getByRole("button", { name: "Show more" }));

    expect(await entry(/Wrong PIN/)).toBeInTheDocument();
    expect(auditCalls().at(-1)?.query.get("cursor")).toBe("c-2");
  });

  it("shows ids to an accountant, who may not read staff or devices", async () => {
    await renderPage(profileWith("audit.view", "report.view"));

    expect(await entry(/Person …00ka01.*Device locked/)).toBeInTheDocument();
    expect(await entry(/Register …00de01.*Wrong PIN/)).toBeInTheDocument();
    expect(server.sent.some((r) => r.path === "/api/v1/users")).toBe(false);
    expect(server.sent.some((r) => r.path === "/api/v1/devices")).toBe(false);
    expect(server.sent.some((r) => r.path === "/api/v1/branches")).toBe(false);
  });

  it("says why a plan without the viewer refuses it", async () => {
    server.refused = true;
    await renderPage();

    expect(await screen.findByRole("alert")).toHaveTextContent("Not in your plan");
    expect(screen.getByText("Reference: req-7")).toBeInTheDocument();
  });

  it("isn't for someone who may see only one branch's log", async () => {
    await renderPage({
      ...sampleProfile,
      permissions: [{ permission: "audit.view", allBranches: false, branchIds: [GALLE] }],
    });

    expect(
      await screen.findByRole("heading", { level: 2, name: "This page isn't for you" }),
    ).toBeInTheDocument();
    expect(auditCalls()).toHaveLength(0);
  });

  it("is in the menu for an owner", async () => {
    await renderPage();

    expect(await screen.findByRole("link", { name: "Audit log" })).toHaveAttribute(
      "href",
      "/settings/audit",
    );
  });
});

describe("changes", () => {
  it("lists only the keys that changed", () => {
    expect(changes({ a: 1, b: "x" }, { a: 1, b: "y", c: true })).toEqual([
      { key: "b", before: "x", after: "y" },
      { key: "c", before: "—", after: "true" },
    ]);
  });

  it("treats a single value as one change, and nothing as none", () => {
    expect(changes("ACTIVE", "LOCKED")).toEqual([{ key: "", before: "ACTIVE", after: "LOCKED" }]);
    expect(changes(undefined, undefined)).toEqual([]);
  });
});

describe("startOf", () => {
  it("starts a period at midnight, counting today", () => {
    const now = new Date(2026, 11, 28, 15, 30);
    expect(startOf("today", now)).toBe(new Date(2026, 11, 28).toISOString());
    expect(startOf("7d", now)).toBe(new Date(2026, 11, 22).toISOString());
    expect(startOf("all", now)).toBeUndefined();
  });
});
