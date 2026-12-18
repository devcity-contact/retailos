// The sign-in pages in the DOM with the app's real routes (ADMA-01): A-01 with its code step, the
// redirect for someone signed out, and A-02 two-step setup. The server is a fake fetch.
import { createApiClient } from "@retailos/api-client";
import { ToastProvider } from "@retailos/ui";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { createMemoryHistory, createRouter, RouterProvider } from "@tanstack/react-router";
import { render, screen, waitFor } from "@testing-library/react";
import { userEvent } from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { routeTree } from "../routeTree.gen";
import { safeRedirect } from "../routes/_auth/login";
import { AuthContext, type Auth } from "./AuthProvider";
import { fakeAuth, sampleProfile } from "./testing";

/** The fake server: one answer per path, and every request it was sent. */
const server = vi.hoisted(() => ({
  answers: new Map<string, (request: Request) => Response | Promise<Response>>(),
  sent: [] as Request[],
}));

vi.mock("./api", () => {
  const fetch = (input: RequestInfo | URL) => {
    const request = input as Request;
    server.sent.push(request.clone());
    const answer = server.answers.get(new URL(request.url).pathname);
    return Promise.resolve(answer ? answer(request) : new Response("not found", { status: 404 }));
  };
  const publicApi = createApiClient({ baseUrl: "https://api.example.lk", fetch });
  return { publicApi, api: publicApi, API_URL: "https://api.example.lk" };
});

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json" } });
const problem = (code: string, status: number, title: string) =>
  new Response(JSON.stringify({ title, status, code, requestId: "0193-req" }), {
    status,
    headers: { "content-type": "application/problem+json" },
  });
const signedInAnswer = (extra: object = {}) =>
  json({
    accessToken: "token-1",
    expiresAt: "2030-01-01T00:00:00Z",
    user: { id: sampleProfile.id, fullName: sampleProfile.fullName, email: sampleProfile.email },
    tenantId: sampleProfile.tenantId,
    branches: sampleProfile.branches,
    twoStepSetupRequired: false,
    ...extra,
  });

beforeEach(() => {
  server.answers.clear();
  server.sent.length = 0;
});

async function renderAt(path: string, auth: Auth) {
  const queryClient = new QueryClient();
  const router = createRouter({
    routeTree,
    context: { queryClient, auth },
    history: createMemoryHistory({ initialEntries: [path] }),
  });
  render(
    <AuthContext value={auth}>
      <QueryClientProvider client={queryClient}>
        <ToastProvider>
          <RouterProvider router={router} />
        </ToastProvider>
      </QueryClientProvider>
    </AuthContext>,
  );
  await screen.findByRole("heading", { level: 1 });
  return router;
}

async function signInWith(email: string, password: string) {
  await userEvent.type(screen.getByLabelText("Work e-mail"), email);
  await userEvent.type(screen.getByLabelText("Password"), password);
  await userEvent.click(screen.getByRole("button", { name: "Continue" }));
}

describe("A-01 sign-in", () => {
  it("sends someone signed out to sign-in, remembering where they were going", async () => {
    const router = await renderAt("/?branch=KDY01", fakeAuth({ status: "signedOut" }));

    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent(
      "Sign in to the back office",
    );
    expect(router.state.location.pathname).toBe("/login");
    expect(router.state.location.search).toEqual({ redirect: "/?branch=KDY01" });
  });

  it("signs in with e-mail and password", async () => {
    server.answers.set("/api/v1/auth/login", () => signedInAnswer());
    const auth = fakeAuth({ status: "signedOut" }, { signedIn: vi.fn() });
    await renderAt("/login", auth);

    await signInWith("sachini@example.lk", "Galle fort at sunset 99");

    await waitFor(() =>
      expect(auth.signedIn).toHaveBeenCalledWith("token-1", "2030-01-01T00:00:00Z", sampleProfile),
    );
  });

  it("shows a refusal with its code and the reference for support", async () => {
    server.answers.set("/api/v1/auth/login", () =>
      problem("AUTH-002", 401, "Wrong e-mail or password"),
    );
    await renderAt("/login", fakeAuth({ status: "signedOut" }));

    await signInWith("sachini@example.lk", "not it");

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Wrong e-mail or passwordAUTH-002Reference: 0193-req",
    );
    expect(screen.getByLabelText("Work e-mail")).toHaveValue("sachini@example.lk");
  });

  it("asks for the app's code, and says so when it is wrong", async () => {
    let tries = 0;
    server.answers.set("/api/v1/auth/login", () =>
      tries++ < 2 ? problem("AUTH-004", 401, "Two-step code needed") : signedInAnswer(),
    );
    const auth = fakeAuth({ status: "signedOut" }, { signedIn: vi.fn() });
    await renderAt("/login", auth);

    await signInWith("sachini@example.lk", "Galle fort at sunset 99");
    expect(await screen.findByRole("heading", { name: "Two-step sign-in" })).toBeInTheDocument();

    await userEvent.type(screen.getByLabelText("Code"), "111 111");
    await userEvent.click(screen.getByRole("button", { name: "Verify and sign in" }));
    expect(await screen.findByText(/The code doesn't match/)).toBeInTheDocument();

    await userEvent.clear(screen.getByLabelText("Code"));
    await userEvent.type(screen.getByLabelText("Code"), "222 333");
    await userEvent.click(screen.getByRole("button", { name: "Verify and sign in" }));

    await waitFor(() => expect(auth.signedIn).toHaveBeenCalled());
    expect(await server.sent.at(-1)?.json()).toEqual({
      email: "sachini@example.lk",
      password: "Galle fort at sunset 99",
      totpCode: "222333",
    });
  });

  it("takes a recovery code instead", async () => {
    server.answers.set("/api/v1/auth/login", async (request) =>
      "recoveryCode" in (await request.json())
        ? signedInAnswer()
        : problem("AUTH-004", 401, "Two-step code needed"),
    );
    const auth = fakeAuth({ status: "signedOut" }, { signedIn: vi.fn() });
    await renderAt("/login", auth);
    await signInWith("sachini@example.lk", "Galle fort at sunset 99");
    await screen.findByRole("heading", { name: "Two-step sign-in" });

    await userEvent.click(screen.getByRole("button", { name: /Use a recovery code/ }));
    await userEvent.type(screen.getByLabelText("Recovery code"), "abcd-efgh");
    await userEvent.click(screen.getByRole("button", { name: "Verify and sign in" }));

    await waitFor(() => expect(auth.signedIn).toHaveBeenCalled());
  });

  it("sends someone who must set up two-step sign-in to set it up", async () => {
    server.answers.set("/api/v1/auth/login", () => signedInAnswer({ twoStepSetupRequired: true }));
    const auth = fakeAuth({ status: "signedOut" }, { setPendingSetup: vi.fn(), signedIn: vi.fn() });
    await renderAt("/login", auth);

    await signInWith("sachini@example.lk", "Galle fort at sunset 99");

    await waitFor(() =>
      expect(auth.setPendingSetup).toHaveBeenCalledWith({
        token: "token-1",
        email: "sachini@example.lk",
      }),
    );
    expect(auth.signedIn).not.toHaveBeenCalled();
  });

  it("says why when the session has ended by itself", async () => {
    await renderAt("/login", fakeAuth({ status: "signedOut", ended: true }));

    expect(screen.getByText(/You've been signed out/)).toBeInTheDocument();
  });
});

describe("A-02 two-step setup", () => {
  const pending = { token: "setup-only", email: "dilan@example.lk" };

  it("is only for someone sign-in sent there", async () => {
    const router = await renderAt("/mfa", fakeAuth({ status: "signedOut" }));

    expect(router.state.location.pathname).toBe("/login");
  });

  it("shows the QR code and key, checks a code, then the recovery codes once", async () => {
    server.answers.set("/api/v1/auth/mfa/setup", () =>
      json({
        otpauthUri: "otpauth://totp/RetailOS:dilan?secret=JBSWY3DPEHPK3PXP",
        secret: "JBSWY3DPEHPK3PXP",
      }),
    );
    server.answers.set("/api/v1/auth/mfa/confirm", async (request) =>
      (await request.json()).code === "123456"
        ? json({ recoveryCodes: ["aaaa-bbbb", "cccc-dddd"] })
        : problem("AUTH-005", 400, "Wrong code"),
    );
    const auth = fakeAuth(
      { status: "signedOut" },
      { pendingSetup: pending, setPendingSetup: vi.fn() },
    );
    await renderAt("/mfa", auth);

    expect(
      await screen.findByRole("img", { name: "QR code for your authenticator app" }),
    ).toBeInTheDocument();
    expect(screen.getByText("JBSW Y3DP EHPK 3PXP")).toBeInTheDocument();
    expect(server.sent[0]?.headers.get("Authorization")).toBe("Bearer setup-only");

    await userEvent.type(screen.getByLabelText("Code from the app"), "999999");
    await userEvent.click(screen.getByRole("button", { name: "Verify" }));
    expect(await screen.findByText(/The code doesn't match/)).toBeInTheDocument();

    await userEvent.clear(screen.getByLabelText("Code from the app"));
    await userEvent.type(screen.getByLabelText("Code from the app"), "123 456");
    await userEvent.click(screen.getByRole("button", { name: "Verify" }));

    const codes = await screen.findByRole("list", { name: "Save your recovery codes" });
    expect(codes).toHaveTextContent("aaaa-bbbbcccc-dddd");
    const finish = screen.getByRole("button", { name: "Finish and sign in" });
    expect(finish).toBeDisabled();
    await userEvent.click(screen.getByLabelText("I have saved these codes"));
    await userEvent.click(finish);

    expect(auth.setPendingSetup).toHaveBeenCalledWith({
      token: "",
      email: pending.email,
      done: true,
    });
  });
});

describe("safeRedirect", () => {
  it("keeps a path of this app and refuses anything else", () => {
    expect(safeRedirect("/reports?branch=KDY01")).toBe("/reports?branch=KDY01");
    expect(safeRedirect(undefined)).toBe("/");
    expect(safeRedirect("https://evil.example")).toBe("/");
    expect(safeRedirect("//evil.example")).toBe("/");
    expect(safeRedirect("/\\evil.example")).toBe("/");
  });
});
