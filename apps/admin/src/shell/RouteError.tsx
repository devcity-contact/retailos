// What a page shows when it can't open (ADMA-04): "Not for you" for a page the person's role
// doesn't include (requirePermission), or the router's own error page for anything else. The
// router uses it for every route.
import { useTranslation } from "@retailos/i18n";
import { ErrorComponent, Link, useMatch, type ErrorComponentProps } from "@tanstack/react-router";
import { Lock } from "lucide-react";
import { ForbiddenError, permissionsOf } from "../auth/permissions";

export function RouteError({ error, ...props }: ErrorComponentProps) {
  if (error instanceof ForbiddenError) return <Forbidden error={error} />;
  return <ErrorComponent error={error} {...props} />;
}

function Forbidden({ error }: { error: ForbiddenError }) {
  const { t } = useTranslation();
  // Inside the shell, its top bar holds the page's h1; on its own (e.g. /onboarding) this is it.
  const inShell = useMatch({ from: "/_app", shouldThrow: false }) !== undefined;
  const Heading = inShell ? "h2" : "h1";
  return (
    <section className="mx-auto flex w-full max-w-[520px] flex-col items-start gap-4 rounded-card border border-divider bg-surface p-8 shadow-card">
      <span className="grid size-12 place-items-center rounded-full bg-subtle text-fg-muted">
        <Lock size={22} aria-hidden />
      </span>
      <Heading className="text-xl font-semibold text-fg">{t("admin.forbidden.title")}</Heading>
      <p className="text-sm text-fg-muted">{t("admin.forbidden.lead")}</p>
      <p className="text-xs text-fg-muted">
        {t("admin.forbidden.needs")}{" "}
        {permissionsOf(error.needs).map((permission, index) => (
          <span key={permission}>
            {index > 0 && ` ${t("admin.forbidden.or")} `}
            <code className="font-mono text-fg">{permission}</code>
          </span>
        ))}
      </p>
      <Link to="/" className="font-semibold text-primary-text hover:underline">
        {t("admin.notFound.back")}
      </Link>
    </section>
  );
}
