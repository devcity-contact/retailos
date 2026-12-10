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
 * - every request carries X-App-Version, X-Device-Id and Accept-Language when they are known;
 * - a Problem Details response (RFC 9457) is thrown as an ApiError, which forms show on the right
 *   fields (WEB-05). Any other failed response, e.g. a proxy's HTML page, comes back as `error`.
 *
 * Updates take the ETag of what was read as their If-Match header (CORE-07); the generated types
 * make it a required parameter of those calls.
 */
export function clientFor<Paths extends object>(options: ClientOptions): Client<Paths> {
  const client = createClient<Paths>({ baseUrl: options.baseUrl, fetch: options.fetch });
  client.use(contextHeaders(options), throwProblems);
  return client;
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
