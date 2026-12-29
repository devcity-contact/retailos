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
import { sampleSession, SessionContext } from "../session";
import { AuthContext, type Auth } from "./AuthProvider";
import { fakeAuth, ownerProfile, sampleProfile } from "./testing";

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
      { pendingSetup: pending, setPendingSetup: vi.fn(), setNotice: vi.fn() },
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

    expect(auth.setNotice).toHaveBeenCalledWith({ kind: "twoStepOn", email: pending.email });
    expect(auth.setPendingSetup).toHaveBeenCalledWith(null);
  });
});

describe("sign-in notices", () => {
  it("says two-step sign-in is on, with the e-mail filled in, once", async () => {
    const auth = fakeAuth(
      { status: "signedOut" },
      { notice: { kind: "twoStepOn", email: "dilan@example.lk" }, setNotice: vi.fn() },
    );
    await renderAt("/login", auth);

    expect(screen.getByRole("status")).toHaveTextContent(/Two-step sign-in is on/);
    expect(screen.getByLabelText("Work e-mail")).toHaveValue("dilan@example.lk");
    expect(auth.setNotice).toHaveBeenCalledWith(null);
  });

  it("leads to the reset page", async () => {
    const router = await renderAt("/login", fakeAuth({ status: "signedOut" }));

    await userEvent.click(screen.getByRole("link", { name: "Forgot password?" }));

    await screen.findByRole("heading", { name: "Reset your password" });
    expect(router.state.location.pathname).toBe("/forgot-password");
  });
});

describe("A-03 forgot password", () => {
  it("asks for a link and answers the same whether or not the e-mail has an account", async () => {
    server.answers.set("/api/v1/auth/password-reset", () => new Response(null, { status: 202 }));
    await renderAt("/forgot-password", fakeAuth({ status: "signedOut" }));

    await userEvent.type(screen.getByLabelText("Work e-mail"), "nobody@example.lk");
    await userEvent.click(screen.getByRole("button", { name: "Send reset link" }));

    expect(await screen.findByRole("heading", { name: "Check your e-mail" })).toBeInTheDocument();
    expect(screen.getByText(/If nobody@example.lk has an account/)).toBeInTheDocument();
    expect(await server.sent[0]?.json()).toEqual({ email: "nobody@example.lk" });
    // A hosted backend sends real e-mail: no Mailpit note (e2e/newShop.spec.ts shows it locally).
    expect(screen.queryByRole("link", { name: "Open Mailpit" })).not.toBeInTheDocument();
  });
});

async function typeNewPassword(password: string, again = password) {
  await userEvent.type(screen.getByLabelText(/^(New password|Choose a password)$/), password);
  await userEvent.type(screen.getByLabelText("Type it again"), again);
}

const noContent = () => new Response(null, { status: 204 });

describe("A-03 reset password", () => {
  const LINK = "/reset-password#token=reset-token-1";

  it("sets the new password with the link's token, then asks to sign in again", async () => {
    server.answers.set("/api/v1/auth/password-reset/confirm", noContent);
    const auth = fakeAuth({ status: "signedOut" }, { setNotice: vi.fn() });
    const router = await renderAt(LINK, auth);

    await typeNewPassword("Tea leaves at 4 in Kandy");
    await userEvent.click(screen.getByRole("button", { name: "Save new password" }));

    await waitFor(() => expect(router.state.location.pathname).toBe("/login"));
    expect(auth.setNotice).toHaveBeenCalledWith({ kind: "passwordChanged" });
    expect(await server.sent[0]?.json()).toEqual({
      token: "reset-token-1",
      newPassword: "Tea leaves at 4 in Kandy",
    });
  });

  it("signs this browser out too when someone was signed in", async () => {
    server.answers.set("/api/v1/auth/password-reset/confirm", noContent);
    const auth = fakeAuth(undefined, { signOut: vi.fn(() => Promise.resolve()) });
    await renderAt(LINK, auth);

    await typeNewPassword("Tea leaves at 4 in Kandy");
    await userEvent.click(screen.getByRole("button", { name: "Save new password" }));

    await waitFor(() => expect(auth.signOut).toHaveBeenCalled());
  });

  it("checks the two typings and the length before sending", async () => {
    await renderAt(LINK, fakeAuth({ status: "signedOut" }));

    await typeNewPassword("short", "shorter");
    await userEvent.click(screen.getByRole("button", { name: "Save new password" }));

    expect(await screen.findByText("Use at least 10 characters")).toBeInTheDocument();
    expect(screen.getByText("The two passwords don't match")).toBeInTheDocument();
    expect(server.sent).toHaveLength(0);
  });

  it("shows the server's refusal on the password field", async () => {
    server.answers.set(
      "/api/v1/auth/password-reset/confirm",
      () =>
        new Response(
          JSON.stringify({
            title: "Invalid request",
            status: 400,
            code: "VAL-001",
            errors: [
              {
                field: "newPassword",
                code: "BREACHED_PASSWORD",
                message: "This password has appeared in a data breach. Choose another one.",
              },
            ],
          }),
          { status: 400, headers: { "content-type": "application/problem+json" } },
        ),
    );
    await renderAt(LINK, fakeAuth({ status: "signedOut" }));

    await typeNewPassword("password1234");
    await userEvent.click(screen.getByRole("button", { name: "Save new password" }));

    expect(await screen.findByText(/appeared in a data breach/)).toBeInTheDocument();
    expect(screen.getByLabelText("New password")).toHaveAttribute("aria-invalid", "true");
  });

  it("offers a new link when this one no longer works", async () => {
    server.answers.set("/api/v1/auth/password-reset/confirm", () =>
      problem("AUTH-009", 400, "Link invalid or expired"),
    );
    await renderAt(LINK, fakeAuth({ status: "signedOut" }));

    await typeNewPassword("Tea leaves at 4 in Kandy");
    await userEvent.click(screen.getByRole("button", { name: "Save new password" }));

    expect(
      await screen.findByRole("heading", { name: "This link no longer works" }),
    ).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Ask for a new link" }));
    await screen.findByRole("heading", { name: "Reset your password" });
  });

  it("knows at once that a link without a token won't work", async () => {
    await renderAt("/reset-password", fakeAuth({ status: "signedOut" }));

    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent(
      "This link no longer works",
    );
  });
});

describe("A-03 accept an invitation", () => {
  it("sets the first password, then asks to sign in", async () => {
    server.answers.set("/api/v1/auth/invitations/accept", noContent);
    const auth = fakeAuth({ status: "signedOut" }, { setNotice: vi.fn() });
    const router = await renderAt("/accept-invitation#token=invite-1", auth);

    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent(
      "Join your shop on RetailOS",
    );
    await typeNewPassword("Galle fort at sunset 99");
    await userEvent.click(screen.getByRole("button", { name: "Accept invitation" }));

    await waitFor(() => expect(router.state.location.pathname).toBe("/login"));
    expect(auth.setNotice).toHaveBeenCalledWith({ kind: "invitationAccepted" });
    expect(await server.sent[0]?.json()).toEqual({
      token: "invite-1",
      password: "Galle fort at sunset 99",
    });
  });

  it("says to ask for a new invitation when this one no longer works", async () => {
    server.answers.set("/api/v1/auth/invitations/accept", () =>
      problem("AUTH-009", 400, "Link invalid or expired"),
    );
    await renderAt("/accept-invitation#token=old", fakeAuth({ status: "signedOut" }));

    await typeNewPassword("Galle fort at sunset 99");
    await userEvent.click(screen.getByRole("button", { name: "Accept invitation" }));

    expect(await screen.findByText(/Ask the person who invited you/)).toBeInTheDocument();
  });
});

describe("A-05 sign-up", () => {
  it("is linked from sign-in", async () => {
    const router = await renderAt("/login", fakeAuth({ status: "signedOut" }));

    await userEvent.click(screen.getByRole("link", { name: "Create your shop" }));

    await screen.findByRole("heading", { name: "Create your shop" });
    expect(router.state.location.pathname).toBe("/signup");
  });

  async function fillSignUp(code = "") {
    await userEvent.type(screen.getByLabelText("Business name"), "Galle Fort Books");
    await userEvent.type(screen.getByLabelText("Your name"), "Nadeesha Silva");
    await userEvent.type(screen.getByLabelText("Work e-mail"), "nadeesha@example.lk");
    await userEvent.type(screen.getByLabelText("Choose a password"), "Galle fort at sunset 99");
    await userEvent.type(screen.getByLabelText("Type it again"), "Galle fort at sunset 99");
    await userEvent.type(screen.getByLabelText("First branch name"), "Galle Fort");
    if (code) await userEvent.type(screen.getByLabelText("Branch code (optional)"), code);
    await userEvent.click(screen.getByRole("button", { name: "Create my shop" }));
  }

  it("creates the shop and asks to confirm the e-mail", async () => {
    server.answers.set("/api/v1/signup", () => json({ tenantId: "t-1" }, 201));
    await renderAt("/signup", fakeAuth({ status: "signedOut" }));

    await fillSignUp("gal01");

    expect(await screen.findByRole("heading", { name: "Check your e-mail" })).toBeInTheDocument();
    expect(screen.getByText(/sent a link to nadeesha@example.lk/)).toBeInTheDocument();
    expect(screen.queryByText(/caught by Mailpit/)).not.toBeInTheDocument();
    expect(await server.sent[0]?.json()).toEqual({
      businessName: "Galle Fort Books",
      ownerName: "Nadeesha Silva",
      email: "nadeesha@example.lk",
      password: "Galle fort at sunset 99",
      branchName: "Galle Fort",
      branchCode: "GAL01",
    });
  });

  it("leaves the branch code to the server when it is empty", async () => {
    server.answers.set("/api/v1/signup", () => json({ tenantId: "t-1" }, 201));
    await renderAt("/signup", fakeAuth({ status: "signedOut" }));

    await fillSignUp();

    await screen.findByRole("heading", { name: "Check your e-mail" });
    expect(await server.sent[0]?.json()).not.toHaveProperty("branchCode");
  });

  it("shows an e-mail that already has an account on its field", async () => {
    server.answers.set(
      "/api/v1/signup",
      () =>
        new Response(
          JSON.stringify({
            title: "Invalid request",
            status: 400,
            code: "VAL-001",
            errors: [
              {
                field: "email",
                code: "EMAIL_TAKEN",
                message: "This e-mail already has an account",
              },
            ],
          }),
          { status: 400, headers: { "content-type": "application/problem+json" } },
        ),
    );
    await renderAt("/signup", fakeAuth({ status: "signedOut" }));

    await fillSignUp();

    expect(await screen.findByText("This e-mail already has an account")).toBeInTheDocument();
    expect(screen.getByLabelText("Work e-mail")).toHaveAttribute("aria-invalid", "true");
  });

  it("checks a branch code before sending", async () => {
    await renderAt("/signup", fakeAuth({ status: "signedOut" }));

    await fillSignUp("G");

    expect(await screen.findByText("Use 2 to 12 capital letters and digits")).toBeInTheDocument();
    expect(server.sent).toHaveLength(0);
  });
});

describe("A-05 confirm e-mail", () => {
  it("confirms the address from the link, then asks to sign in", async () => {
    server.answers.set("/api/v1/signup/verify", () => new Response(null, { status: 204 }));
    const auth = fakeAuth({ status: "signedOut" }, { setNotice: vi.fn() });
    const router = await renderAt("/confirm-email#token=confirm-1", auth);

    await waitFor(() => expect(router.state.location.pathname).toBe("/login"));
    expect(auth.setNotice).toHaveBeenCalledWith({ kind: "emailConfirmed" });
    expect(server.sent).toHaveLength(1);
    expect(await server.sent[0]?.json()).toEqual({ token: "confirm-1" });
  });

  it("says an old link no longer works", async () => {
    server.answers.set("/api/v1/signup/verify", () => problem("AUTH-009", 400, "Link invalid"));
    await renderAt("/confirm-email#token=old", fakeAuth({ status: "signedOut" }));

    expect(
      await screen.findByRole("heading", { name: "This link no longer works" }),
    ).toBeInTheDocument();
    expect(screen.getByText(/we'll send a new link/)).toBeInTheDocument();
  });
});

describe("after sign-in", () => {
  it("opens the wizard when the shop's setup isn't finished", async () => {
    server.answers.set("/api/v1/onboarding", () =>
      json({ finished: false, next: "BUSINESS", steps: [] }),
    );
    server.answers.set("/api/v1/tenant", () => json({ name: "Galle Fort Books", version: 0 }));
    const router = await renderAt(
      "/login",
      fakeAuth({ status: "signedIn", profile: ownerProfile, setupDue: true }),
    );

    expect(router.state.location.pathname).toBe("/onboarding");
  });

  it("goes where they were heading otherwise", async () => {
    const router = await renderAt(
      "/login?redirect=%2F%3Fbranch%3DKDY01",
      fakeAuth({ status: "signedIn", profile: sampleProfile, setupDue: false }),
    );

    expect(router.state.location.pathname).toBe("/");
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
