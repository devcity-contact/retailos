// Who is signed in when the app starts (ADMA-01): the refresh cookie and GET /api/v1/me, or sign-in;
// signing out, and a session that ends by itself.
import { createApiClient } from "@retailos/api-client";
import { act, render, screen, waitFor } from "@testing-library/react";
import { userEvent } from "@testing-library/user-event";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { i18n } from "../i18n";
import { AuthProvider, useAuth } from "./AuthProvider";
import { AuthSession } from "./session";
import { sampleProfile } from "./testing";

const server = vi.hoisted(() => ({ sent: [] as Request[] }));

vi.mock("./api", () => {
  const fetch = (input: RequestInfo | URL) => {
    server.sent.push(input as Request);
    return Promise.resolve(new Response(null, { status: 204 }));
  };
  const api = createApiClient({ baseUrl: "https://api.example.lk", fetch });
  return { api, publicApi: api, API_URL: "https://api.example.lk" };
});

beforeEach(() => {
  server.sent.length = 0;
});

function Probe() {
  const { state, signOut } = useAuth();
  return (
    <>
      <p>
        {state.status}
        {state.status === "signedIn" ? ` ${state.profile.fullName}` : ""}
        {state.status === "signedOut" && state.ended ? " ended" : ""}
      </p>
      <button onClick={() => void signOut()}>Sign out</button>
    </>
  );
}

/** A session whose refresh answers `ok`, so the provider can be started without a server. */
function sessionRefreshing(ok: boolean) {
  const session = new AuthSession(createApiClient({ baseUrl: "https://x" }));
  vi.spyOn(session, "refresh").mockResolvedValue(ok);
  return session;
}

describe("AuthProvider", () => {
  it("continues a session from the refresh cookie and asks who it is", async () => {
    const loadProfile = vi.fn().mockResolvedValue(sampleProfile);
    render(
      <AuthProvider session={sessionRefreshing(true)} loadProfile={loadProfile}>
        <Probe />
      </AuthProvider>,
    );

    expect(screen.getByText("starting")).toBeInTheDocument();
    expect(await screen.findByText("signedIn Sachini Kumari")).toBeInTheDocument();
  });

  it("shows the app in the language the person chose, on any browser (ADMA-11)", async () => {
    render(
      <AuthProvider
        session={sessionRefreshing(true)}
        loadProfile={() => Promise.resolve({ ...sampleProfile, language: "ta" as const })}
      >
        <Probe />
      </AuthProvider>,
    );

    await screen.findByText("signedIn Sachini Kumari");
    await waitFor(() => expect(i18n.language).toBe("ta"));
    await i18n.changeLanguage("en");
  });

  it("shows sign-in without a session", async () => {
    const loadProfile = vi.fn();
    render(
      <AuthProvider session={sessionRefreshing(false)} loadProfile={loadProfile}>
        <Probe />
      </AuthProvider>,
    );

    expect(await screen.findByText("signedOut")).toBeInTheDocument();
    expect(loadProfile).not.toHaveBeenCalled();
  });

  it("asks who has just signed in, for their roles and permissions (ADMA-04)", async () => {
    const full = { ...sampleProfile, roles: [{ id: "r-1", name: "Owner", branchId: null }] };
    let auth: ReturnType<typeof useAuth> | undefined;
    function Grab() {
      auth = useAuth();
      return null;
    }
    render(
      <AuthProvider
        session={sessionRefreshing(false)}
        loadProfile={() => Promise.resolve(full)}
        loadSetupDue={() => Promise.resolve(false)}
      >
        <Grab />
        <Probe />
      </AuthProvider>,
    );
    await screen.findByText("signedOut");

    await act(() => auth?.signedIn("token-1", "2030-01-01T00:00:00Z", sampleProfile));

    expect(auth?.state).toEqual({ status: "signedIn", profile: full, setupDue: false });
  });

  it("signs out on the server and here", async () => {
    const session = sessionRefreshing(true);
    session.keep("token-1", "2030-01-01T00:00:00Z");
    render(
      <AuthProvider session={session} loadProfile={() => Promise.resolve(sampleProfile)}>
        <Probe />
      </AuthProvider>,
    );
    await screen.findByText("signedIn Sachini Kumari");

    await userEvent.click(screen.getByRole("button", { name: "Sign out" }));

    expect(await screen.findByText("signedOut")).toBeInTheDocument();
    expect(server.sent[0]?.url).toBe("https://api.example.lk/api/v1/auth/logout");
    expect(await session.accessToken()).toBeUndefined();
  });

  it("notices when the session ends by itself", async () => {
    const session = sessionRefreshing(true);
    let end: (() => void) | undefined;
    vi.spyOn(session, "onEnded").mockImplementation((listener) => {
      end = listener;
      return () => undefined;
    });
    render(
      <AuthProvider session={session} loadProfile={() => Promise.resolve(sampleProfile)}>
        <Probe />
      </AuthProvider>,
    );
    await screen.findByText("signedIn Sachini Kumari");

    act(() => end?.());

    expect(screen.getByText("signedOut ended")).toBeInTheDocument();
  });
});
