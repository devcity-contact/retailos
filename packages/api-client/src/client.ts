// The typed API clients (CORE-11): openapi-fetch over the types openapi-typescript generates from the
// backend's OpenAPI documents (backend/openapi/*.json → src/generated/). Paths, parameters, bodies and
// responses come from the server's own description, so a request the server can't take doesn't compile.
// Money and quantities are strings there (INV-03): turn them into Decimal in register-core, never number.
import createClient, { type Client, type Middleware } from "openapi-fetch";
import type { paths as ApiPaths } from "./generated/api";
import type { paths as SyncPaths } from "./generated/sync";
import { ApiError, problemFrom } from "./problem";

export interface ClientOptions {
  /** The server's origin, e.g. "https://api.example.lk". Paths already start with /api/v1 or /sync/v1. */
  baseUrl: string;
  /** Sent as X-App-Version, e.g. "1.6.0" (../Doc/api.html#headers). */
  appVersion?: string;
  /** Sent as X-Device-Id: the register's UUID. */
  deviceId?: string;
  /** Asked before every request: the user's language, sent as Accept-Language ("en", "si", "ta"). */
  language?: () => string;
  /**
   * Asked before every request that doesn't set its own Authorization: the access token, kept in
   * memory only (ADMA-01). It may refresh the token first; undefined sends the request without one.
   */
  accessToken?: () => string | undefined | Promise<string | undefined>;
  /**
   * "include" for the admin app: the browser then sends the refresh cookie, which only the
   * /api/v1/auth paths get (AUTN-10). The API allows it from the admin app's origin only.
   */
  credentials?: RequestCredentials;
  /** Another fetch, e.g. in tests. */
  fetch?: typeof globalThis.fetch;
}

/** The admin and register REST API (/api/v1). */
export function createApiClient(options: ClientOptions): Client<ApiPaths> {
  return clientFor<ApiPaths>(options);
}

/** Register sync (/sync/v1). */
export function createSyncClient(options: ClientOptions): Client<SyncPaths> {
  return clientFor<SyncPaths>(options);
}

/**
 * A client for any generated `paths` type, with the RetailOS headers and errors:
 * - every request carries X-App-Version, X-Device-Id and Accept-Language when they are known, and
 *   the access token when there is one;
 * - a Problem Details response (RFC 9457) is thrown as an ApiError, which forms show on the right
 *   fields (WEB-05). Any other failed response, e.g. a proxy's HTML page, comes back as `error`.
 *
 * Updates take the ETag of what was read as their If-Match header (CORE-07); the generated types
 * make it a required parameter of those calls.
 */
export function clientFor<Paths extends object>(options: ClientOptions): Client<Paths> {
  const client = createClient<Paths>({
    baseUrl: options.baseUrl,
    ...(options.fetch ? { fetch: options.fetch } : {}),
    ...(options.credentials ? { credentials: options.credentials } : {}),
  });
  client.use(contextHeaders(options), throwProblems);
  if (options.accessToken) client.use(bearerToken(options.accessToken));
  return client;
}

function bearerToken(accessToken: NonNullable<ClientOptions["accessToken"]>): Middleware {
  return {
    async onRequest({ request }) {
      // A call may bring its own, e.g. the token that only sets up two-step sign-in.
      if (request.headers.has("Authorization")) return request;
      const token = await accessToken();
      if (token) request.headers.set("Authorization", `Bearer ${token}`);
      return request;
    },
  };
}

function contextHeaders({ appVersion, deviceId, language }: ClientOptions): Middleware {
  return {
    onRequest({ request }) {
      if (appVersion) request.headers.set("X-App-Version", appVersion);
      if (deviceId) request.headers.set("X-Device-Id", deviceId);
      const lang = language?.();
      if (lang) request.headers.set("Accept-Language", lang);
      return request;
    },
  };
}

const throwProblems: Middleware = {
  async onResponse({ response }) {
    if (response.ok) return undefined;
    const problem = await problemFrom(response.clone());
    if (problem) throw new ApiError(problem);
    return undefined;
  },
};
