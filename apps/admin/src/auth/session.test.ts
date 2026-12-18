// The in-memory session (ADMA-01): the token is refreshed before it runs out, one refresh at a time,
// and a refused cookie ends the session while a lost connection doesn't.
import { createApiClient } from "@retailos/api-client";
import { describe, expect, it, vi } from "vitest";
import { AuthSession, REFRESH_MARGIN_MS } from "./session";

const T0 = Date.parse("2026-12-18T10:00:00Z");
const at = (ms: number) => new Date(T0 + ms).toISOString();

function problem(status: number, code: string) {
  return new Response(JSON.stringify({ title: code, status, code }), {
    status,
    headers: { "content-type": "application/problem+json" },
  });
}

function refreshed(token: string, expiresInMs: number) {
  return new Response(JSON.stringify({ accessToken: token, expiresAt: at(expiresInMs) }), {
    status: 200,
    headers: { "content-type": "application/json" },
  });
}

/** A session whose server answers refreshes with `answer`, at a clock the test moves. */
function sessionAnswering(answer: () => Response | Promise<Response>, locks?: LockManager) {
  let now = T0;
  const fetch = vi.fn(() => Promise.resolve(answer()));
  const api = createApiClient({ baseUrl: "https://api.example.lk", fetch });
  const session = new AuthSession(api, () => now, locks);
  return {
    session,
    fetch,
    advance: (ms: number) => {
      now += ms;
    },
  };
}

describe("AuthSession", () => {
  it("uses the token it was given while it has more than a minute left", async () => {
    const { session, fetch } = sessionAnswering(() => refreshed("new", 600_000));
    session.keep("first", at(600_000));

    expect(await session.accessToken()).toBe("first");
    expect(fetch).not.toHaveBeenCalled();
  });

  it("refreshes a token in its last minute before using it", async () => {
    const { session, fetch, advance } = sessionAnswering(() => refreshed("second", 1_200_000));
    session.keep("first", at(600_000));
    advance(600_000 - REFRESH_MARGIN_MS + 1);

    expect(await session.accessToken()).toBe("second");
    expect(fetch).toHaveBeenCalledOnce();
    const request = fetch.mock.calls[0] as unknown as [Request];
    expect(request[0].url).toBe("https://api.example.lk/api/v1/auth/refresh");
  });

  it("sends one refresh for calls made at the same time, since the cookie works once", async () => {
    let release: ((response: Response) => void) | undefined;
    const { session, fetch } = sessionAnswering(
      () => new Promise<Response>((resolve) => (release = resolve)),
    );
    session.keep("first", at(1_000));

    const calls = [session.accessToken(), session.accessToken(), session.accessToken()];
    await vi.waitFor(() => expect(fetch).toHaveBeenCalled());
    release?.(refreshed("second", 600_000));

    expect(await Promise.all(calls)).toEqual(["second", "second", "second"]);
    expect(fetch).toHaveBeenCalledOnce();
  });

  it("refreshes under a lock shared with the app's other tabs", async () => {
    const request = vi.fn((_name: string, work: () => Promise<unknown>) => work());
    const locks = { request } as unknown as LockManager;
    const { session } = sessionAnswering(() => refreshed("second", 600_000), locks);

    expect(await session.refresh()).toBe(true);
    expect(request).toHaveBeenCalledWith("retailos-admin-refresh", expect.any(Function));
  });

  it("ends the session when the cookie is refused", async () => {
    const { session } = sessionAnswering(() => problem(401, "AUTH-001"));
    const ended = vi.fn();
    session.onEnded(ended);
    session.keep("first", at(1_000));

    expect(await session.accessToken()).toBeUndefined();
    expect(ended).toHaveBeenCalledOnce();
    expect(await session.accessToken()).toBeUndefined();
  });

  it("keeps the token while it lasts when the server can't be reached", async () => {
    const { session } = sessionAnswering(() => {
      throw new TypeError("Failed to fetch");
    });
    const ended = vi.fn();
    session.onEnded(ended);
    session.keep("first", at(30_000));

    expect(await session.accessToken()).toBe("first");
    expect(ended).not.toHaveBeenCalled();
  });

  it("starts without a session when there is no cookie, without calling it an ending", async () => {
    const { session } = sessionAnswering(() => problem(401, "AUTH-001"));
    const ended = vi.fn();
    session.onEnded(ended);

    expect(await session.refresh()).toBe(false);
    expect(ended).not.toHaveBeenCalled();
  });
});
