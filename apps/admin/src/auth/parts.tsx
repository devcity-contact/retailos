// Pieces the pages before sign-in share (ADMA-01, ADMA-02): the heading, a notice, where e-mails go
// on this computer, the two new-password fields, and reading the one-time token of an e-mailed link.
import { useTranslation } from "@retailos/i18n";
import { FormTextField } from "@retailos/ui";
import { useLocation } from "@tanstack/react-router";
import { Info } from "lucide-react";
import { useEffect, useState, type ReactNode } from "react";
import { z } from "zod";
import { API_URL } from "./api";

export function CardHeading({ title, lead }: { title: ReactNode; lead?: ReactNode }) {
  return (
    <div className="flex flex-col gap-1.5">
      <h1 className="text-2xl font-semibold text-fg">{title}</h1>
      {lead && <p className="text-sm text-fg-muted">{lead}</p>}
    </div>
  );
}

export function Notice({ children }: { children: ReactNode }) {
  return (
    <div
      role="status"
      className="flex items-start gap-2 rounded-control bg-primary-tint px-4 py-3 text-sm text-primary-text"
    >
      <Info size={18} aria-hidden className="mt-px flex-none" />
      <span>{children}</span>
    </div>
  );
}

/** Mailpit's inbox in the local stack (infra/docker-compose.yml), or VITE_MAILPIT_URL. */
export const MAILPIT_URL = import.meta.env.VITE_MAILPIT_URL || "http://localhost:8025";

/** Whether the app talks to a backend on this computer, whose e-mails Mailpit catches. */
export function isLocalBackend(api: string = API_URL): boolean {
  try {
    return ["localhost", "127.0.0.1", "[::1]"].includes(new URL(api).hostname);
  } catch {
    return false;
  }
}

/**
 * After an e-mail is sent, on a local backend only: it is in Mailpit, never a real inbox (../Doc/
 * user-guide.html#try). Staging and production show nothing.
 */
export function LocalMailbox({ api = API_URL }: { api?: string }) {
  const { t } = useTranslation();
  if (!isLocalBackend(api)) return null;
  return (
    <Notice>
      {t("admin.localMail.lead")}{" "}
      <a href={MAILPIT_URL} target="_blank" rel="noreferrer" className="font-semibold underline">
        {t("admin.localMail.open")}
      </a>
    </Notice>
  );
}

/** The server's rule (AUTN-02, PasswordPolicy): 10 to 128 characters; it also refuses breached ones. */
export const PASSWORD_MIN = 10;
export const PASSWORD_MAX = 128;

/** A new password, checked here as the server will; the breached list is the server's alone. */
export const newPassword = () => z.string().min(PASSWORD_MIN).max(PASSWORD_MAX);

/** For `.refine`: the second typing must match the first. */
export const typedTwice = (mismatch: string) => ({ message: mismatch, path: ["repeat"] });

/**
 * The new password and its second typing. `name` is the field the server names in its VAL-001
 * errors (newPassword for a reset, password for an invitation), so a refused password, too short
 * or breached, shows on that field.
 */

export function NewPasswordFields({
  name,
  label,
  focus = true,
}: {
  name: string;
  label: string;
  /** Put the cursor in it when the page opens: when it is the page's first field. */
  focus?: boolean;
}) {
  const { t } = useTranslation();
  const [shown, setShown] = useState(false);
  const type = shown ? "text" : "password";
  return (
    <>
      <FormTextField
        name={name}
        label={label}
        type={type}
        autoComplete="new-password"
        hint={t("admin.password.hint", { min: PASSWORD_MIN })}
        autoFocus={focus}
      />
      <FormTextField
        name="repeat"
        label={t("admin.password.repeat")}
        type={type}
        autoComplete="new-password"
      />
      <label className="flex items-center gap-2.5 text-sm text-fg">
        <input
          type="checkbox"
          checked={shown}
          onChange={(event) => setShown(event.target.checked)}
          className="size-4 accent-primary"
        />
        {t("admin.password.show")}
      </label>
    </>
  );
}

/**
 * The token of an e-mailed link: after "#token=", so it never reaches a server's logs. Read once,
 * then taken off the address bar, so it doesn't stay in the browser's history.
 */
export function useLinkToken(): string | null {
  const { hash } = useLocation();
  const [token] = useState(() => new URLSearchParams(hash).get("token"));
  useEffect(() => {
    if (globalThis.location?.hash) {
      history.replaceState(history.state, "", location.pathname + location.search);
    }
  }, []);
  return token;
}
