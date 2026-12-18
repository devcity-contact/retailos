// A-05: the page the sign-up e-mail links to, /confirm-email#token=… (ADMA-03; POST
// /api/v1/signup/verify, BIZ-01). It confirms the owner's address as soon as it opens, then sends
// them to sign in. An old link is no use; signing in sends a new one (AUTH-015).
import { ApiError } from "@retailos/api-client";
import { useTranslation } from "@retailos/i18n";
import { Button } from "@retailos/ui";
import { createFileRoute, useNavigate } from "@tanstack/react-router";
import { useEffect, useRef, useState } from "react";
import { publicApi } from "../../auth/api";
import { useAuth } from "../../auth/AuthProvider";
import { CardHeading, useLinkToken } from "../../auth/parts";

/** The link was used, replaced by a newer one, or has expired. */
const LINK_INVALID = "AUTH-009";

export const Route = createFileRoute("/_auth/confirm-email")({
  component: ConfirmEmailPage,
});

function ConfirmEmailPage() {
  const { t } = useTranslation();
  const { setNotice } = useAuth();
  const navigate = useNavigate();
  const token = useLinkToken();
  const [outcome, setOutcome] = useState<"checking" | "expired" | "failed">(
    token ? "checking" : "expired",
  );
  // The token works once: confirm it once, also when React runs effects twice in development.
  const started = useRef(false);

  useEffect(() => {
    if (!token || started.current) return;
    started.current = true;
    publicApi
      .POST("/api/v1/signup/verify", { body: { token } })
      .then(async () => {
        setNotice({ kind: "emailConfirmed" });
        await navigate({ to: "/login" });
      })
      .catch((error: unknown) => {
        setOutcome(
          error instanceof ApiError && error.problem.code === LINK_INVALID ? "expired" : "failed",
        );
      });
  }, [token, setNotice, navigate]);

  if (outcome === "checking") {
    return <CardHeading title={t("admin.confirmEmail.checking")} />;
  }
  return (
    <>
      <CardHeading
        title={t(
          outcome === "expired" ? "admin.reset.expiredTitle" : "admin.confirmEmail.failedTitle",
        )}
        lead={t(
          outcome === "expired"
            ? "admin.confirmEmail.expiredLead"
            : "admin.confirmEmail.failedLead",
        )}
      />
      <Button variant="primary" size="lg" onClick={() => void navigate({ to: "/login" })}>
        {t("admin.forgot.back")}
      </Button>
    </>
  );
}
