// The signed-in session (ADMA-01, ../Doc/security.html#tokens): the access token lives in this
// object only, never in storage a script or an extension could read later. It lasts 10 minutes; a
// call made in its last minute first trades the refresh cookie (HttpOnly, SameSite=Strict, sent to
// /api/v1/auth only) for a new one. The cookie is used up and replaced on every refresh, so two
// refreshes must never send the same one: here one refresh at a time, and across tabs one at a
// time too (Web Locks), each sending the cookie the last one left.
import { ApiError, type createApiClient } from "@retailos/api-client";
import { z } from "zod";

type Api = ReturnType<typeof createApiClient>;

/** Who is signed in: what the shell shows. From sign-in, or GET /api/v1/me after a reload. */
export const profileSchema = z.object({
  id: z.string(),
  fullName: z.string(),
  email: z.string(),
  tenantId: z.string(),
  branches: z.array(z.object({ id: z.string(), code: z.string(), name: z.string() })),
  /** From GET /api/v1/me (ADMA-04); sign-in's own answer has none. */
  roles: z
    .array(z.object({ id: z.string(), name: z.string(), branchId: z.string().nullish() }))
    .default([]),
  permissions: z
    .array(
      z.object({
        permission: z.string(),
        allBranches: z.boolean(),
        branchIds: z.array(z.string()).default([]),
      }),
    )
    .default([]),
  /** The language they chose (ADMA-11), applied when they sign in; none until they choose. */
  language: z.enum(["en", "si", "ta"]).nullish(),
});

export type Profile = z.infer<typeof profileSchema>;

/** A token this close to running out is refreshed before it is used. */
export const REFRESH_MARGIN_MS = 60_000;

const LOCK = "retailos-admin-refresh";

export class AuthSession {
  private token: { value: string; expiresAt: number } | null = null;
  private refreshing: Promise<boolean> | null = null;
  private readonly ended = new Set<() => void>();

  constructor(
    private readonly publicApi: Api,
    private readonly now: () => number = Date.now,
    private readonly locks: LockManager | undefined = globalThis.navigator?.locks,
  ) {}

  /** Keeps a token from sign-in or refresh. */
  keep(accessToken: string, expiresAt: string): void {
    this.token = { value: accessToken, expiresAt: Date.parse(expiresAt) };
  }

  /** Drops the token, e.g. after signing out. */
  forget(): void {
    this.token = null;
  }

  /** Called when the session ends by itself: the refresh cookie was refused. */
  onEnded(listener: () => void): () => void {
    this.ended.add(listener);
    return () => this.ended.delete(listener);
  }

  /** The token for the next call, refreshed first if it is about to run out; undefined if none. */
  async accessToken(): Promise<string | undefined> {
    if (this.token && this.token.expiresAt - this.now() > REFRESH_MARGIN_MS) {
      return this.token.value;
    }
    if (!this.token) return undefined;
    return (await this.refresh()) ? this.token?.value : undefined;
  }

  /** Trades the refresh cookie for a new token; false when there is no session to continue. */
  refresh(): Promise<boolean> {
    this.refreshing ??= this.refreshOnce().finally(() => {
      this.refreshing = null;
    });
    return this.refreshing;
  }

  private async refreshOnce(): Promise<boolean> {
    const hadToken = this.token !== null;
    try {
      const call = () => this.publicApi.POST("/api/v1/auth/refresh");
      const { data, response } = this.locks ? await this.locks.request(LOCK, call) : await call();
      if (data?.accessToken && data.expiresAt) {
        this.keep(data.accessToken, data.expiresAt);
        return true;
      }
      // A proxy's error page: the server is away, not the session over.
      if (response.status >= 500) return this.stillGood();
    } catch (error) {
      // Offline, or the server failed: the token, while it lasts, is still good. A refusal
      // (Problem Details, e.g. 401 AUTH-001) ends the session.
      if (!(error instanceof ApiError) || error.problem.status >= 500) return this.stillGood();
    }
    this.forget();
    if (hadToken) this.ended.forEach((listener) => listener());
    return false;
  }

  private stillGood(): boolean {
    return this.token !== null && this.token.expiresAt > this.now();
  }
}
