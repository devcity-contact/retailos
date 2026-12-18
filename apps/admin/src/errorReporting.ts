// Error reporting to Sentry or GlitchTip (OBS-01, ../Doc/operations.html#errors). Off unless the
// build sets VITE_SENTRY_DSN. Only unexpected errors are sent, never personal data: no IP or
// cookies, no session replay, no console output, URLs without their query string, and e-mail
// addresses, phone numbers and tokens masked like the server's log lines.
import * as Sentry from "@sentry/react";
import type { Breadcrumb, ErrorEvent } from "@sentry/react";

const HIDDEN = "***";

const BEARER = /\b(Bearer|Basic)\s+[A-Za-z0-9._~+/=-]+/gi;
const JWT = /\beyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]*/g;
const SECRET_FIELD =
  /(\b[\w.-]*?(?:pin|password|passwd|pwd|passcode|secret|token|api[_-]?key|otp|authorization|cookie)"?\s*[:=]\s*)("(?:[^"\\]|\\.)*"|[^\s,;&}\]]+)/gi;
const EMAIL = /(?<![\w.%+-])[A-Za-z0-9._%+-]+@([A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)+)/g;
const PHONE =
  /(?<![\w.+/-])(?:(?:(?:\+|00)94[ -]?|0)\d{2}[ -]?\d{3}[ -]?\d{4}|\+\d{1,3}(?:[ -]?\d){6,13})(?![\w-]|\.\d)/g;

/** The text with tokens, secrets, e-mail addresses and phone numbers hidden. */
export function mask(text: string): string;
export function mask(text: string | undefined): string | undefined;
export function mask(text: string | undefined): string | undefined {
  if (!text) {
    return text;
  }
  return text
    .replace(BEARER, `$1 ${HIDDEN}`)
    .replace(JWT, HIDDEN)
    .replace(SECRET_FIELD, (_, name: string, value: string) =>
      value.startsWith('"') ? `${name}"${HIDDEN}"` : `${name}${HIDDEN}`,
    )
    .replace(EMAIL, `${HIDDEN}@$1`)
    .replace(PHONE, (phone) => HIDDEN + phone.replace(/\D/g, "").slice(-3));
}

/** A URL without its query string or fragment, which can carry personal data. */
export function withoutQuery(url: string | undefined): string | undefined {
  return url?.split(/[?#]/)[0];
}

/** What may leave the browser of an error event. */
export function cleanEvent(event: ErrorEvent): ErrorEvent {
  if (event.message) {
    event.message = mask(event.message);
  }
  for (const exception of event.exception?.values ?? []) {
    exception.value = mask(exception.value);
  }
  if (event.request) {
    event.request = { url: withoutQuery(event.request.url), method: event.request.method };
  }
  // People are ids: the admin app sets none yet (ADMA tasks), and never an e-mail or IP.
  delete event.user;
  event.breadcrumbs = event.breadcrumbs
    ?.map(cleanBreadcrumb)
    .filter((crumb): crumb is Breadcrumb => crumb !== null);
  return event;
}

/** What may leave the browser of a breadcrumb; null drops it. */
export function cleanBreadcrumb(breadcrumb: Breadcrumb): Breadcrumb | null {
  // Console output can hold anything the page had.
  if (breadcrumb.category === "console") {
    return null;
  }
  const data = breadcrumb.data ? { ...breadcrumb.data } : undefined;
  if (data) {
    for (const key of ["url", "from", "to"]) {
      if (typeof data[key] === "string") {
        data[key] = withoutQuery(data[key] as string);
      }
    }
  }
  return { ...breadcrumb, message: mask(breadcrumb.message), data };
}

/** Starts error reporting if this build has a DSN; does nothing otherwise. */
export function startErrorReporting(): void {
  const dsn = import.meta.env.VITE_SENTRY_DSN;
  if (!dsn) {
    return;
  }
  Sentry.init({
    dsn,
    environment: import.meta.env.VITE_SENTRY_ENVIRONMENT ?? import.meta.env.MODE,
    release: import.meta.env.VITE_RELEASE
      ? `retailos-admin@${import.meta.env.VITE_RELEASE}`
      : undefined,
    // Collect nothing about the person or the request beyond what cleanEvent keeps.
    dataCollection: {
      userInfo: false,
      cookies: false,
      httpHeaders: false,
      httpBodies: [],
      urlQueryParams: false,
    },
    // Errors only: no tracing (OBS-02 is OpenTelemetry), no session replay, no feedback widget.
    tracesSampleRate: 0,
    beforeSend: (event) => cleanEvent(event),
    beforeBreadcrumb: (breadcrumb) => cleanBreadcrumb(breadcrumb),
  });
}

/** React 19 root error handler: reports an error no error boundary caught, when reporting is on. */
export const reportUncaughtError = Sentry.reactErrorHandler();
