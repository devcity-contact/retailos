// A made-up backend for the end-to-end tests (ADMA-01): Playwright answers the admin app's calls to
// the API, with the CORS headers a real server sends, so the production build runs without one.
import type { Page, Route } from "@playwright/test";

const API = "http://localhost:8080";

export const PROFILE = {
  id: "0193f6c2-0000-7000-8000-000000000001",
  fullName: "Sachini Kumari",
  email: "sachini@example.lk",
  tenantId: "0193f6c2-0000-7000-8000-0000000000aa",
  branches: [
    { id: "0193f6c2-0000-7000-8000-0000000000b1", code: "CMB01", name: "Colombo 03" },
    { id: "0193f6c2-0000-7000-8000-0000000000b2", code: "KDY01", name: "Kandy" },
    { id: "0193f6c2-0000-7000-8000-0000000000b3", code: "GAL01", name: "Galle" },
  ],
};

const token = () => ({
  accessToken: "e2e-token",
  tokenType: "Bearer",
  expiresAt: new Date(Date.now() + 10 * 60_000).toISOString(),
});

interface Answer {
  status: number;
  body?: unknown;
  problem?: boolean;
}

/**
 * Answers the API paths the app calls; a refresh succeeds only while someone is signed in. `login`
 * may answer sign-in itself; undefined signs them in.
 */
export async function fakeApi(
  page: Page,
  {
    signedIn = true,
    login,
  }: { signedIn?: boolean; login?: (body: Record<string, string>) => Answer | undefined } = {},
) {
  let session = signedIn;
  const origin = new URL(page.url() === "about:blank" ? "http://localhost:4173" : page.url())
    .origin;
  const cors = {
    "access-control-allow-origin": origin,
    "access-control-allow-credentials": "true",
    "access-control-allow-headers": "Authorization, Content-Type, Accept, Accept-Language",
    "access-control-allow-methods": "GET, POST, PUT, PATCH, DELETE",
  };
  const answer = (route: Route, { status, body, problem }: Answer) =>
    route.fulfill({
      status,
      headers: {
        ...cors,
        "content-type": problem ? "application/problem+json" : "application/json",
      },
      body: body === undefined ? "" : JSON.stringify(body),
    });
  const refused = {
    status: 401,
    problem: true,
    body: { title: "Sign-in required", status: 401, code: "AUTH-001" },
  };

  await page.route(`${API}/api/v1/**`, async (route) => {
    const request = route.request();
    if (request.method() === "OPTIONS") return route.fulfill({ status: 204, headers: cors });
    const path = new URL(request.url()).pathname;
    switch (path) {
      case "/api/v1/auth/refresh":
        return answer(route, session ? { status: 200, body: token() } : refused);
      case "/api/v1/me":
        return answer(route, session ? { status: 200, body: PROFILE } : refused);
      case "/api/v1/auth/logout":
        session = false;
        return answer(route, { status: 204 });
      case "/api/v1/auth/mfa/setup":
        return answer(route, {
          status: 200,
          body: {
            otpauthUri: "otpauth://totp/RetailOS:e2e?secret=JBSWY3DPEHPK3PXP&issuer=RetailOS",
            secret: "JBSWY3DPEHPK3PXP",
          },
        });
      case "/api/v1/auth/mfa/confirm":
        return answer(route, { status: 200, body: { recoveryCodes: ["aaaa-bbbb", "cccc-dddd"] } });
      case "/api/v1/auth/password-reset":
        return answer(route, { status: 202 });
      case "/api/v1/auth/password-reset/confirm":
      case "/api/v1/auth/invitations/accept":
        return answer(route, { status: 204 });
      case "/api/v1/auth/login": {
        const result = login?.(request.postDataJSON() as Record<string, string>) ?? {
          status: 200,
          body: {
            ...token(),
            user: { id: PROFILE.id, fullName: PROFILE.fullName, email: PROFILE.email },
            tenantId: PROFILE.tenantId,
            branches: PROFILE.branches,
            twoStepSetupRequired: false,
          },
        };
        if (result.status === 200) session = true;
        return answer(route, result);
      }
      default:
        return answer(route, {
          status: 404,
          problem: true,
          body: { title: "Not found", status: 404, code: "REQ-001" },
        });
    }
  });
}
