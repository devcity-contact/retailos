// A-83 Devices in the DOM with the app's real routes (ADMA-08), against a fake server.
import { createApiClient } from "@retailos/api-client";
import { ToastProvider } from "@retailos/ui";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { createMemoryHistory, createRouter, RouterProvider } from "@tanstack/react-router";
import { render, screen, waitFor, within } from "@testing-library/react";
import { userEvent } from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { AuthContext } from "../auth/AuthProvider";
import type { Profile } from "../auth/session";
import { fakeAuth, ownerProfile, profileWith } from "../auth/testing";
import { routeTree } from "../routeTree.gen";
import { sessionFrom, SessionContext } from "../session";
import { RouteError } from "../shell/RouteError";
import { matches, type Device } from "./api";

const GALLE = "0193f6c2-0000-7000-8000-0000000000b3";
const KANDY = "0193f6c2-0000-7000-8000-0000000000b2";
const ago = (minutes: number) => new Date(Date.now() - minutes * 60_000).toISOString();

type Row = Record<string, unknown>;

const server = vi.hoisted(() => ({
  devices: [] as Row[],
  sent: [] as { method: string; path: string; body: unknown }[],
}));

vi.mock("../auth/api", () => {
  const json = (body: unknown, status = 200) =>
    new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json" } });
  const fetch = async (input: RequestInfo | URL) => {
    const request = input as Request;
    const path = new URL(request.url).pathname;
    const text = await request.text();
    const body = (text ? JSON.parse(text) : undefined) as Row | undefined;
    server.sent.push({ method: request.method, path, body });
    const [, id, action] = /^\/api\/v1\/devices\/([^/]+)(?:\/(\w+))?$/.exec(path) ?? [];
    const device = server.devices.find((d) => d["id"] === id);
    if (device && action === "lock") {
      Object.assign(device, { status: "LOCKED", attention: ["LOCKED"], online: false });
      return new Response(null, { status: 204 });
    }
    if (device && action === "unlock") {
      Object.assign(device, { status: "ACTIVE", attention: [] });
      return new Response(null, { status: 204 });
    }
    if (device && request.method === "GET") {
      return json({
        device,
        recentHeartbeats: [
          { at: ago(3), queueDepth: 0, printerStatus: "OK" },
          { at: ago(8), queueDepth: 2, printerStatus: "PAPER_LOW" },
        ],
      });
    }
    switch (path) {
      case "/api/v1/devices":
        return json(server.devices);
      case "/api/v1/branches":
        return json([
          { id: GALLE, code: "GAL01", name: "Galle Fort", version: 0 },
          { id: KANDY, code: "KDY01", name: "Kandy", version: 0 },
        ]);
      default:
        return new Response("not found", { status: 404 });
    }
  };
  const api = createApiClient({ baseUrl: "https://api.example.lk", fetch });
  return { api, publicApi: api, API_URL: "https://api.example.lk" };
});

beforeEach(() => {
  server.devices = [
    {
      id: "d-1",
      branchId: GALLE,
      registerCode: "R01",
      registerName: "Front counter",
      platform: "WINDOWS",
      status: "ACTIVE",
      appVersion: "1.6.0",
      online: true,
      lastSeenAt: ago(1),
      enrolledAt: "2026-11-02T04:30:00Z",
      attention: [],
      lastHeartbeat: {
        at: ago(1),
        queueDepth: 0,
        blockedItems: 0,
        printerStatus: "OK",
        freeDiskMb: 61_440,
        clockSkewMs: 1_000,
        lastPushAt: ago(1),
        lastPullAt: ago(2),
      },
    },
    {
      id: "d-2",
      branchId: GALLE,
      registerCode: "R02",
      platform: "ANDROID",
      status: "ACTIVE",
      appVersion: "1.6.0",
      online: false,
      lastSeenAt: ago(2 * 24 * 60),
      attention: ["OFFLINE_OVER_A_DAY", "SALES_WAITING_OFFLINE"],
      lastHeartbeat: { queueDepth: 7, blockedItems: 0, printerStatus: "PAPER_LOW" },
    },
    {
      id: "d-3",
      branchId: KANDY,
      registerCode: "R01",
      platform: "WINDOWS",
      status: "LOCKED",
      appVersion: "1.6.0",
      online: false,
      lastSeenAt: ago(30),
      attention: ["LOCKED"],
    },
    {
      id: "d-4",
      branchId: KANDY,
      registerCode: "R02",
      platform: "WINDOWS",
      status: "ACTIVE",
      appVersion: "1.2.0",
      online: true,
      lastSeenAt: ago(1),
      attention: ["BELOW_MINIMUM_VERSION", "CLOCK_OFF"],
      lastHeartbeat: { queueDepth: 0, blockedItems: 2, clockSkewMs: -11 * 60_000 },
    },
  ];
  server.sent = [];
});

async function renderPage(profile: Profile = ownerProfile) {
  const auth = fakeAuth({ status: "signedIn", profile });
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const router = createRouter({
    routeTree,
    context: { queryClient, auth },
    history: createMemoryHistory({ initialEntries: ["/settings/devices"] }),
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

const row = (name: string) => screen.findByRole("button", { name: new RegExp(name) });
const card = (name: string) => screen.findByRole("region", { name });
/** A check's line: its label is a <dt> (the recent contacts table has the same words). */
const check = async (card: HTMLElement, label: string) =>
  within(card).getByText(label, { selector: "dt" }).closest("div") as HTMLElement;

describe("A-83 devices", () => {
  it("lists the enrolled registers with their branch, version and state", async () => {
    await renderPage();

    expect(await screen.findByRole("heading", { level: 2, name: "4 registers" })).toBeVisible();
    expect(await row("GAL01-R01")).toHaveTextContent(/Windows · v1\.6\.0 · in touch now.*Online/);
    expect(await row("GAL01-R02")).toHaveTextContent(
      /Android .*seen 2 days ago · 7 sales waiting.*Needs help/,
    );
    expect(await row("KDY01-R01")).toHaveTextContent("Locked");
    expect(await row("GAL01-R01")).toHaveAttribute("aria-pressed", "true");
  });

  it("filters to the ones that need help, are offline, or run an old version", async () => {
    await renderPage();
    await row("GAL01-R01");

    await userEvent.click(screen.getByRole("button", { name: "Needs help · 3" }));
    expect(screen.queryByRole("button", { name: /GAL01-R01/ })).toBeNull();
    expect(screen.getAllByRole("button", { name: /(GAL|KDY)01-R0/ })).toHaveLength(3);

    await userEvent.click(screen.getByRole("button", { name: "Offline" }));
    expect(
      screen.getAllByRole("button", { name: /(GAL|KDY)01-R0/ }).map((b) => b.textContent),
    ).toEqual([expect.stringContaining("GAL01-R02"), expect.stringContaining("KDY01-R01")]);

    await userEvent.click(screen.getByRole("button", { name: "Old version" }));
    expect(screen.getAllByRole("button", { name: /(GAL|KDY)01-R0/ })).toHaveLength(1);
    expect(await card("KDY01-R02")).toBeVisible();
  });

  it("shows a healthy register's checks and recent contacts", async () => {
    await renderPage();
    const details = await card("GAL01-R01");

    expect(await check(details, "Connection")).toHaveTextContent("Online");
    expect(await check(details, "Sales waiting to sync")).toHaveTextContent("0");
    expect(await check(details, "Clock")).toHaveTextContent("Correct");
    expect(await check(details, "Printer")).toHaveTextContent("Ready");
    expect(within(details).getByText("60 GB")).toBeVisible();
    expect(within(details).getByText(/Front counter · Windows · Galle Fort/)).toBeVisible();
    await userEvent.click(await within(details).findByText("Recent contacts"));
    expect(within(details).getByText("Paper low")).toBeVisible();
  });

  it("says what is wrong with one that needs help", async () => {
    await renderPage();
    await userEvent.click(await row("KDY01-R02"));
    const details = await card("KDY01-R02");

    expect(await check(details, "App version")).toHaveTextContent("1.2.0 · must update");
    expect(await check(details, "Clock")).toHaveTextContent("11 minutes slow");
    expect(await check(details, "Blocked items")).toHaveTextContent("2 items: support will look");
    expect(within(details).getByText(/sales are flagged for review/)).toBeVisible();

    await userEvent.click(await row("GAL01-R02"));
    const offline = await card("GAL01-R02");
    expect(within(offline).getByText(/7 sales are saved on it/)).toBeVisible();
    expect(await check(offline, "Printer")).toHaveTextContent("Paper low");
    expect(await check(offline, "Connection")).toHaveTextContent("Offline · last seen 2 days ago");
  });

  it("locks a device with a reason, asked for first", async () => {
    await renderPage();
    await userEvent.click(
      within(await card("GAL01-R01")).getByRole("button", { name: "Lock device" }),
    );
    const dialog = await screen.findByRole("dialog", { name: "Lock GAL01-R01?" });

    await userEvent.click(within(dialog).getByRole("button", { name: "Lock device" }));
    expect(server.sent.filter((r) => r.path.endsWith("/lock"))).toHaveLength(0);

    await userEvent.type(within(dialog).getByLabelText("Reason"), "Tablet stolen");
    await userEvent.click(within(dialog).getByRole("button", { name: "Lock device" }));

    expect(await screen.findByText("GAL01-R01 locked")).toBeInTheDocument();
    expect(server.sent.find((r) => r.path === "/api/v1/devices/d-1/lock")?.body).toEqual({
      reason: "Tablet stolen",
    });
    await waitFor(async () =>
      expect(within(await card("GAL01-R01")).getByRole("button", { name: "Unlock" })).toBeVisible(),
    );
  });

  it("unlocks a locked device with a reason", async () => {
    await renderPage();
    await userEvent.click(await row("KDY01-R01"));
    await userEvent.click(within(await card("KDY01-R01")).getByRole("button", { name: "Unlock" }));
    const dialog = await screen.findByRole("dialog", { name: "Unlock KDY01-R01?" });

    await userEvent.type(within(dialog).getByLabelText("Reason"), "Found in the stock room");
    await userEvent.click(within(dialog).getByRole("button", { name: "Unlock" }));

    expect(await screen.findByText("KDY01-R01 unlocked")).toBeInTheDocument();
    expect(server.sent.find((r) => r.path === "/api/v1/devices/d-3/unlock")?.body).toEqual({
      reason: "Found in the stock room",
    });
  });

  it("goes back to Branches & registers", async () => {
    await renderPage();

    expect(await screen.findByRole("link", { name: "Branches & registers" })).toHaveAttribute(
      "href",
      "/settings/branches",
    );
  });

  it("isn't for someone without device.manage", async () => {
    await renderPage(profileWith("tenant.settings"));

    expect(
      await screen.findByRole("heading", { level: 2, name: "This page isn't for you" }),
    ).toBeInTheDocument();
    expect(server.sent).toHaveLength(0);
  });
});

describe("matches", () => {
  const device = (attention: Device["attention"], online = true): Device => ({ attention, online });

  it("sorts devices into the filters", () => {
    expect(matches(device([]), "help")).toBe(false);
    expect(matches(device(["CLOCK_OFF"]), "help")).toBe(true);
    expect(matches(device([], false), "offline")).toBe(true);
    expect(matches(device(["BELOW_MINIMUM_VERSION"]), "old")).toBe(true);
    expect(matches(device(["LOCKED"]), "old")).toBe(false);
  });
});
