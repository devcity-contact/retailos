// The API clients of the admin app (ADMA-01). Every call goes with the user's language, and the
// browser sends the refresh cookie to /api/v1/auth (credentials: "include"). `api` adds the access
// token, refreshed first when it is about to run out; `publicApi` is for the calls that hand tokens
// out (sign-in, refresh), so refreshing never waits on itself.
import { createApiClient } from "@retailos/api-client";
import { i18n } from "../i18n";
import { AuthSession } from "./session";

/** The backend's origin: VITE_API_URL at build time, the local backend in development. */
export const API_URL = import.meta.env.VITE_API_URL || "http://localhost:8080";

const shared = {
  baseUrl: API_URL,
  credentials: "include",
  language: () => i18n.language,
} as const;

export const publicApi = createApiClient(shared);

/** The one session of this tab: the access token, in memory only. */
export const session = new AuthSession(publicApi);

export const api = createApiClient({ ...shared, accessToken: () => session.accessToken() });
