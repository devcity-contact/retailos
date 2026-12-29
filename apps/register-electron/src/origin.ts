// The register UI is served from app://register/ (REGA-01), never file:// or http: a page there is
// the only one the shell trusts. ../Doc/security.html#register-security.

export const APP_SCHEME = "app";
export const APP_ORIGIN = "app://register";
export const START_URL = `${APP_ORIGIN}/index.html`;

/**
 * true for a URL of the register's own page. By scheme and host: Node's URL gives a custom
 * scheme's origin as "null".
 */
export function isAppUrl(url: string): boolean {
  try {
    const parsed = new URL(url);
    return parsed.protocol === `${APP_SCHEME}:` && parsed.host === "register";
  } catch {
    return false;
  }
}

/**
 * The server the register talks to, as an origin. Started from the repository it defaults to the
 * local backend; an installed app only talks to HTTPS (TLS, ../Doc/security.html#register-security).
 */
export function apiOrigin(configured: string | undefined, packaged: boolean): string {
  const url = new URL(configured || "http://localhost:8080");
  const local = url.hostname === "localhost" || url.hostname === "127.0.0.1";
  if (url.protocol !== "https:" && !(url.protocol === "http:" && local && !packaged)) {
    throw new Error(`The register talks to its server over HTTPS only, not ${url.origin}`);
  }
  return url.origin;
}

/**
 * Whether the window may load or call a URL: its own page, and the server. Anything else (another
 * site, a file, a plain-HTTP page) is refused before it leaves the app. DevTools need their own
 * scheme while developing.
 */
export function mayRequest(url: string, api: string, packaged: boolean): boolean {
  if (isAppUrl(url)) return true;
  let parsed: URL;
  try {
    parsed = new URL(url);
  } catch {
    return false;
  }
  if (parsed.origin === api) return true;
  return !packaged && parsed.protocol === "devtools:";
}
