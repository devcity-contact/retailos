// The register window's Content Security Policy (REGA-01), sent with every page of app://register.
// Scripts and styles only from the app's own files: no inline script, no eval, no remote code.
// React's style props use the CSSOM, which CSP allows. ../Doc/security.html#register-security.

export function contentSecurityPolicy(api: string): string {
  return [
    "default-src 'none'",
    "script-src 'self'",
    "style-src 'self'",
    "img-src 'self' data: blob:",
    "font-src 'self'",
    `connect-src 'self' ${api}`,
    "manifest-src 'self'",
    "worker-src 'self'",
    "base-uri 'none'",
    "form-action 'none'",
    "frame-ancestors 'none'",
    "frame-src 'none'",
    "object-src 'none'",
  ].join("; ");
}
