// What My profile reads and changes (ADMA-11, A-90): the signed-in person's own account. Always
// themselves: the server takes who from the token.
import type { ApiComponents } from "@retailos/api-client";
import { useQuery } from "@tanstack/react-query";
import { api, session } from "../auth/api";

export type Me = ApiComponents["schemas"]["MeView"];
export type SignIn = ApiComponents["schemas"]["SessionView"];

export const meKey = ["me"] as const;
export const sessionsKey = ["me", "sessions"] as const;

/** The person as the server has them now: the language and two-step state included. */
export function useMe() {
  return useQuery({
    queryKey: meKey,
    queryFn: async () => (await api.GET("/api/v1/me")).data ?? null,
  });
}

export function useSignIns() {
  return useQuery({
    queryKey: sessionsKey,
    queryFn: async () => (await api.GET("/api/v1/me/sessions")).data ?? [],
  });
}

/**
 * A new password. The server ends every other sign-in and raises the token version, so this
 * browser's token is no use any more: a refresh, with this sign-in's cookie, gets a new one.
 */
export async function changePassword(currentPassword: string, newPassword: string) {
  await api.PUT("/api/v1/me/password", { body: { currentPassword, newPassword } });
  await session.refresh();
}

export async function endSignIn(id: string) {
  await api.DELETE("/api/v1/me/sessions/{id}", { params: { path: { id } } });
}

/** "Edge on Windows" from a browser's User-Agent; null when it can't be told. */
export function browserOf(userAgent: string | undefined): { browser: string; os: string } | null {
  if (!userAgent) return null;
  const browser = /Edg\//.test(userAgent)
    ? "Edge"
    : /OPR\//.test(userAgent)
      ? "Opera"
      : /Firefox\//.test(userAgent)
        ? "Firefox"
        : /Chrome\//.test(userAgent)
          ? "Chrome"
          : /Safari\//.test(userAgent)
            ? "Safari"
            : null;
  const os = /Android/.test(userAgent)
    ? "Android"
    : /iPhone|iPad/.test(userAgent)
      ? "iOS"
      : /Windows/.test(userAgent)
        ? "Windows"
        : /Mac OS X|Macintosh/.test(userAgent)
          ? "macOS"
          : /Linux/.test(userAgent)
            ? "Linux"
            : null;
  return browser && os ? { browser, os } : null;
}
