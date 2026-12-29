// Serves the register UI's build (apps/register/dist) as app://register/… (REGA-01): only files
// inside that folder, of the kinds a web build has, each with the window's CSP.
import { extname, resolve, sep } from "node:path";

const TYPES: Record<string, string> = {
  ".html": "text/html; charset=utf-8",
  ".js": "text/javascript; charset=utf-8",
  ".mjs": "text/javascript; charset=utf-8",
  ".css": "text/css; charset=utf-8",
  ".json": "application/json",
  ".svg": "image/svg+xml",
  ".png": "image/png",
  ".jpg": "image/jpeg",
  ".webp": "image/webp",
  ".ico": "image/x-icon",
  ".woff2": "font/woff2",
  ".woff": "font/woff",
  ".map": "application/json",
};

/**
 * The file an app:// URL names, under `root`, with its content type; null for anything outside
 * the folder (an encoded ..%2f or ..%5c, another host) or of a kind the build doesn't have.
 */
export function appFile(root: string, url: string): { path: string; type: string } | null {
  let parsed: URL;
  try {
    parsed = new URL(url);
  } catch {
    return null;
  }
  if (parsed.host !== "register") return null;
  let relative: string;
  try {
    relative = decodeURIComponent(parsed.pathname);
  } catch {
    return null;
  }
  if (relative === "/" || relative === "") relative = "/index.html";
  // No NUL, and no backslash: a separator on Windows, so never part of a web build's path.
  if (relative.includes("\0") || relative.includes("\\")) return null;
  const base = resolve(root);
  const path = resolve(base, `.${relative}`);
  if (!path.startsWith(base + sep)) return null;
  const type = TYPES[extname(path).toLowerCase()];
  return type ? { path, type } : null;
}
