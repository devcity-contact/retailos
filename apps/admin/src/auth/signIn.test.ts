// Signing in (ADMA-01): the three answers the page handles, and the refusals it shows.
import { ApiError, createApiClient } from "@retailos/api-client";
import { describe, expect, it, vi } from "vitest";
import { signIn } from "./signIn";
import { fakeAuth, sampleProfile } from "./testing";

const json = (body: unknown, status = 200, type = "application/json") =>
  new Response(JSON.stringify(body), { status, headers: { "content-type": type } });

const signedIn = (extra: object = {}) =>
  json({
    accessToken: "token-1",
    tokenType: "Bearer",
    expiresAt: "2026-12-18T10:10:00Z",
    user: { id: sampleProfile.id, fullName: sampleProfile.fullName, email: sampleProfile.email },
    tenantId: sampleProfile.tenantId,
    branches: sampleProfile.branches,
    twoStepSetupRequired: false,
    ...extra,
  });

function apiAnswering(response: Response) {
  const fetch = vi.fn<typeof globalThis.fetch>(() => Promise.resolve(response));
  return { api: createApiClient({ baseUrl: "https://api.example.lk", fetch }), fetch };
}

const credentials = { email: "sachini@example.lk", password: "Galle fort at sunset 99" };

describe("signIn", () => {
  it("keeps the token and the person", async () => {
    const { api } = apiAnswering(signedIn());
    const auth = fakeAuth({ status: "signedOut" }, { signedIn: vi.fn() });

    expect(await signIn(api, auth, credentials)).toBe("signedIn");
    expect(auth.signedIn).toHaveBeenCalledWith("token-1", "2026-12-18T10:10:00Z", sampleProfile);
  });

  it("asks for a code when the account has two-step sign-in", async () => {
    const { api, fetch } = apiAnswering(
      json(
        { title: "Two-step code needed", status: 401, code: "AUTH-004" },
        401,
        "application/problem+json",
      ),
    );

    expect(
      await signIn(api, fakeAuth({ status: "signedOut" }), { ...credentials, totpCode: "123456" }),
    ).toBe("codeNeeded");
    expect(await (fetch.mock.calls[0]?.[0] as Request).json()).toEqual({
      ...credentials,
      totpCode: "123456",
    });
  });

  it("goes to setup with the setup-only token, which signs no one in", async () => {
    const { api } = apiAnswering(signedIn({ twoStepSetupRequired: true }));
    const auth = fakeAuth({ status: "signedOut" }, { signedIn: vi.fn(), setPendingSetup: vi.fn() });

    expect(await signIn(api, auth, credentials)).toBe("setupNeeded");
    expect(auth.setPendingSetup).toHaveBeenCalledWith({
      token: "token-1",
      email: credentials.email,
    });
    expect(auth.signedIn).not.toHaveBeenCalled();
  });

  it("throws any other refusal for the form to show", async () => {
    const { api } = apiAnswering(
      json(
        { title: "Wrong e-mail or password", status: 401, code: "AUTH-002", requestId: "r-1" },
        401,
        "application/problem+json",
      ),
    );

    await expect(
      signIn(api, fakeAuth({ status: "signedOut" }), credentials),
    ).rejects.toBeInstanceOf(ApiError);
  });

  it("refuses an answer without a token, such as a proxy's page", async () => {
    const { api } = apiAnswering(new Response("<html>Bad gateway</html>", { status: 502 }));

    await expect(signIn(api, fakeAuth({ status: "signedOut" }), credentials)).rejects.toThrow(
      "without a token",
    );
  });
});
