// A-90 My profile in the DOM with the app's real routes (ADMA-11), against a fake server.
import { createApiClient } from "@retailos/api-client";
import { ToastProvider } from "@retailos/ui";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { createMemoryHistory, createRouter, RouterProvider } from "@tanstack/react-router";
import { render, screen, waitFor, within } from "@testing-library/react";
import { userEvent } from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AuthContext } from "../auth/AuthProvider";
import type { Profile } from "../auth/session";
import { fakeAuth, profileWith, sampleProfile } from "../auth/testing";
import { i18n } from "../i18n";
import { routeTree } from "../routeTree.gen";
import { sessionFrom, SessionContext } from "../session";
import { RouteError } from "../shell/RouteError";
import { browserOf } from "./api";

const EDGE = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0 Edg/131.0";
const ANDROID =
  "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36";
const IPHONE = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) Version/18.1 Safari/604.1";

type Row = Record<string, unknown>;

const server = vi.hoisted(() => ({
  me: {} as Row,
  sessions: [] as Row[],
  refreshed: 0,
  sent: [] as { method: string; path: string; body: unknown }[],
}));

vi.mock("../auth/api", () => {
  const json = (body: unknown, status = 200) =>
    new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json" } });
  const problem = (code: string, title: string, status = 400) =>
    new Response(JSON.stringify({ title, status, code }), {
      status,
      headers: { "content-type": "application/problem+json" },
    });
  const fetch = async (input: RequestInfo | URL) => {
    const request = input as Request;
    const path = new URL(request.url).pathname;
    const text = await request.text();
    const body = (text ? JSON.parse(text) : undefined) as Row | undefined;
    server.sent.push({ method: request.method, path, body });
    const ended = /^\/api\/v1\/me\/sessions\/(.+)$/.exec(path)?.[1];
    if (ended && request.method === "DELETE") {
      server.sessions = server.sessions.filter((s) => s["id"] !== ended);
      return new Response(null, { status: 204 });
    }
    switch (`${request.method} ${path}`) {
      case "GET /api/v1/me":
        return json(server.me);
      case "GET /api/v1/me/sessions":
        return json(server.sessions);
      case "PUT /api/v1/me/language":
        server.me = { ...server.me, language: body?.["language"] };
        return new Response(null, { status: 204 });
      case "PUT /api/v1/me/password":
        if (body?.["currentPassword"] !== "Sigiriya rock at noon 7") {
          return problem("AUTH-016", "The current password isn't right");
        }
        return new Response(null, { status: 204 });
      case "POST /api/v1/auth/mfa/setup":
        return json({
          otpauthUri: "otpauth://totp/RetailOS:sachini?secret=JBSWY3DPEHPK3PXP&issuer=RetailOS",
          secret: "JBSWY3DPEHPK3PXP",
        });
      case "POST /api/v1/auth/mfa/confirm":
        if (body?.["code"] !== "123456") return problem("AUTH-005", "Wrong code");
        server.me = { ...server.me, twoStepEnabled: true };
        return json({ recoveryCodes: ["aaaa-bbbb", "cccc-dddd"] });
      default:
        return new Response("not found", { status: 404 });
    }
  };
  const api = createApiClient({ baseUrl: "https://api.example.lk", fetch });
  const session = {
    refresh: async () => {
      server.refreshed += 1;
      return true;
    },
  };
  return { api, publicApi: api, session, API_URL: "https://api.example.lk" };
});

beforeEach(() => {
  server.me = {
    id: sampleProfile.id,
    fullName: "Sachini Kumari",
    email: "sachini@example.lk",
    roles: [{ id: "r-1", name: "Manager" }],
    permissions: [],
    branches: [],
    twoStepEnabled: false,
    twoStepRequired: false,
  };
  server.sessions = [
    {
      id: "s-here",
      userAgent: EDGE,
      startedAt: "2026-12-27T03:00:00Z",
      lastUsedAt: "2026-12-28T04:00:00Z",
      current: true,
    },
    {
      id: "s-phone",
      userAgent: ANDROID,
      startedAt: "2026-12-20T03:00:00Z",
      lastUsedAt: "2026-12-26T04:00:00Z",
      current: false,
    },
  ];
  server.refreshed = 0;
  server.sent = [];
});

afterEach(async () => {
  await i18n.changeLanguage("en");
});

async function renderPage(profile: Profile = profileWith("sale.create"), at = "/account") {
  const auth = fakeAuth({ status: "signedIn", profile });
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const router = createRouter({
    routeTree,
    context: { queryClient, auth },
    history: createMemoryHistory({ initialEntries: [at] }),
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

const card = (name: string) => screen.findByRole("region", { name });
const sent = (method: string, path: string) =>
  server.sent.filter((r) => r.method === method && r.path === path);

describe("A-90 my profile", () => {
  it("shows the person, and is open to anyone signed in", async () => {
    await renderPage();

    const you = await card("Sachini Kumari");
    expect(within(you).getByText("sachini@example.lk")).toBeVisible();
    expect(within(you).getByText("Manager")).toBeVisible();
    expect(within(you).getByRole("button", { name: "Sign out" })).toBeVisible();
    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent("My profile");
  });

  it("is opened from the person's name in the menu", async () => {
    await renderPage(profileWith("sale.create"), "/");

    expect(await screen.findByRole("link", { name: "Sachini Kumari: my profile" })).toHaveAttribute(
      "href",
      "/account",
    );
  });

  it("keeps the chosen language with the account", async () => {
    await renderPage();
    const language = await card("Language");

    await userEvent.click(within(language).getByRole("button", { name: "සිංහල" }));

    await waitFor(() => expect(i18n.language).toBe("si"));
    expect(sent("PUT", "/api/v1/me/language")[0]?.body).toEqual({ language: "si" });
  });

  it("changes the password, then refreshes to stay signed in here", async () => {
    await renderPage();
    const password = await card("Password");

    await userEvent.type(
      within(password).getByLabelText("Current password"),
      "Sigiriya rock at noon 7",
    );
    await userEvent.type(
      within(password).getByLabelText("New password"),
      "Adam's Peak before dawn 9",
    );
    await userEvent.type(within(password).getByLabelText(/again/), "Adam's Peak before dawn 9");
    await userEvent.click(within(password).getByRole("button", { name: "Change password" }));

    expect(
      await screen.findByText("Password changed: you're signed out everywhere else"),
    ).toBeInTheDocument();
    expect(sent("PUT", "/api/v1/me/password")[0]?.body).toEqual({
      currentPassword: "Sigiriya rock at noon 7",
      newPassword: "Adam's Peak before dawn 9",
    });
    expect(server.refreshed).toBe(1);
    expect(within(password).getByLabelText("Current password")).toHaveValue("");
  });

  it("says when the current password is wrong", async () => {
    await renderPage();
    const password = await card("Password");

    await userEvent.type(within(password).getByLabelText("Current password"), "not it");
    await userEvent.type(
      within(password).getByLabelText("New password"),
      "Adam's Peak before dawn 9",
    );
    await userEvent.type(within(password).getByLabelText(/again/), "Adam's Peak before dawn 9");
    await userEvent.click(within(password).getByRole("button", { name: "Change password" }));

    expect(await within(password).findByText(/The current password isn't right/)).toBeVisible();
    expect(server.refreshed).toBe(0);
  });

  it("checks the new password is typed the same twice before sending", async () => {
    await renderPage();
    const password = await card("Password");

    await userEvent.type(
      within(password).getByLabelText("Current password"),
      "Sigiriya rock at noon 7",
    );
    await userEvent.type(
      within(password).getByLabelText("New password"),
      "Adam's Peak before dawn 9",
    );
    await userEvent.type(within(password).getByLabelText(/again/), "Adam's Peak before dawn 8");
    await userEvent.click(within(password).getByRole("button", { name: "Change password" }));

    expect(await within(password).findByText(/don't match|aren't the same/i)).toBeVisible();
    expect(sent("PUT", "/api/v1/me/password")).toHaveLength(0);
  });

  it("sets up two-step sign-in: the app's code, then the recovery codes once", async () => {
    await renderPage();
    const twoStep = await card("Two-step sign-in");
    expect(within(twoStep).getByText("Off")).toBeVisible();

    await userEvent.click(within(twoStep).getByRole("button", { name: "Set up" }));
    expect(await within(twoStep).findByText("JBSW Y3DP EHPK 3PXP")).toBeVisible();
    await userEvent.type(within(twoStep).getByLabelText("Code from the app"), "654321");
    await userEvent.click(within(twoStep).getByRole("button", { name: "Verify" }));
    expect(await within(twoStep).findByText(/The code doesn't match/)).toBeVisible();

    const code = within(twoStep).getByLabelText("Code from the app");
    await userEvent.clear(code);
    await userEvent.type(code, "123456");
    await userEvent.click(within(twoStep).getByRole("button", { name: "Verify" }));

    expect(await within(twoStep).findByText("aaaa-bbbb")).toBeVisible();
    const done = within(twoStep).getByRole("button", { name: "Done" });
    expect(done).toBeDisabled();
    await userEvent.click(within(twoStep).getByRole("checkbox"));
    await userEvent.click(done);

    expect(await screen.findByText("Two-step sign-in is on")).toBeInTheDocument();
    expect(await within(await card("Two-step sign-in")).findByText("On")).toBeVisible();
  });

  it("says two-step sign-in stays on when a role needs it", async () => {
    server.me = { ...server.me, twoStepEnabled: true, twoStepRequired: true };
    await renderPage();
    const twoStep = await card("Two-step sign-in");

    expect(within(twoStep).getByText("Always on: a role of yours needs it.")).toBeVisible();
    expect(within(twoStep).queryByRole("button", { name: "Set up" })).toBeNull();
  });

  it("lists where the person is signed in, and signs another browser out", async () => {
    await renderPage();
    const signIns = await card("Where you're signed in");

    expect(await within(signIns).findByText("Edge on Windows")).toBeVisible();
    expect(within(signIns).getByText("This browser")).toBeVisible();
    expect(within(signIns).queryByRole("button", { name: "Sign out everywhere else" })).toBeNull();

    await userEvent.click(
      within(signIns).getByRole("button", { name: "Sign out Chrome on Android" }),
    );

    expect(await screen.findByText("Signed out of 1 other browser")).toBeInTheDocument();
    expect(sent("DELETE", "/api/v1/me/sessions/s-phone")).toHaveLength(1);
    await waitFor(() => expect(within(signIns).queryByText("Chrome on Android")).toBeNull());
  });

  it("signs out everywhere else at once", async () => {
    server.sessions.push({
      id: "s-iphone",
      userAgent: IPHONE,
      startedAt: "2026-12-21T03:00:00Z",
      lastUsedAt: "2026-12-22T04:00:00Z",
      current: false,
    });
    await renderPage();
    const signIns = await card("Where you're signed in");

    await userEvent.click(
      await within(signIns).findByRole("button", { name: "Sign out everywhere else" }),
    );

    expect(await screen.findByText("Signed out of 2 other browsers")).toBeInTheDocument();
    expect(server.sent.filter((r) => r.method === "DELETE").map((r) => r.path)).toEqual([
      "/api/v1/me/sessions/s-phone",
      "/api/v1/me/sessions/s-iphone",
    ]);
  });
});

describe("browserOf", () => {
  it("names the browser and the system", () => {
    expect(browserOf(EDGE)).toEqual({ browser: "Edge", os: "Windows" });
    expect(browserOf(ANDROID)).toEqual({ browser: "Chrome", os: "Android" });
    expect(browserOf(IPHONE)).toEqual({ browser: "Safari", os: "iOS" });
    expect(
      browserOf("Mozilla/5.0 (X11; Linux x86_64; rv:133.0) Gecko/20100101 Firefox/133.0"),
    ).toEqual({ browser: "Firefox", os: "Linux" });
    expect(browserOf("curl/8.0")).toBeNull();
    expect(browserOf(undefined)).toBeNull();
  });
});
