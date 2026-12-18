// A-03 Reset password (ADMA-02, ../Doc/ui-screens.html; prototype #login): the page the reset e-mail
// links to, /reset-password#token=…. A new password, typed twice (POST
// /api/v1/auth/password-reset/confirm, AUTN-14); the server checks its length and the breached list
// and signs the person out everywhere. Then sign-in, with a note.
import { ApiError } from "@retailos/api-client";
import { useTranslation } from "@retailos/i18n";
import { Button, Form, FormError, FormSubmit, useZodForm } from "@retailos/ui";
import { createFileRoute, useNavigate } from "@tanstack/react-router";
import { useState } from "react";
import { publicApi } from "../../auth/api";
import { useAuth } from "../../auth/AuthProvider";
import { z } from "zod";
import {
  CardHeading,
  NewPasswordFields,
  newPassword,
  typedTwice,
  useLinkToken,
} from "../../auth/parts";

/** The link was used, replaced by a newer one, or has expired. */
const LINK_INVALID = "AUTH-009";

export const Route = createFileRoute("/_auth/reset-password")({
  component: ResetPasswordPage,
});

function ResetPasswordPage() {
  const { t } = useTranslation();
  const auth = useAuth();
  const navigate = useNavigate();
  const token = useLinkToken();
  const [expired, setExpired] = useState(!token);
  const form = useZodForm(
    z
      .object({ newPassword: newPassword(), repeat: z.string() })
      .refine((v) => v.newPassword === v.repeat, typedTwice(t("admin.password.mismatch"))),
    { defaultValues: { newPassword: "", repeat: "" } },
  );

  async function submit(values: { newPassword: string }) {
    try {
      await publicApi.POST("/api/v1/auth/password-reset/confirm", {
        body: { token: token ?? "", newPassword: values.newPassword },
      });
    } catch (error) {
      if (error instanceof ApiError && error.problem.code === LINK_INVALID) {
        setExpired(true);
        return;
      }
      throw error;
    }
    // Every session of the account has ended, this browser's too.
    if (auth.state.status === "signedIn") await auth.signOut();
    auth.setNotice({ kind: "passwordChanged" });
    await navigate({ to: "/login" });
  }

  if (expired) {
    return (
      <>
        <CardHeading title={t("admin.reset.expiredTitle")} lead={t("admin.reset.expiredLead")} />
        <Button
          variant="primary"
          size="lg"
          onClick={() => void navigate({ to: "/forgot-password" })}
        >
          {t("admin.reset.askAgain")}
        </Button>
        <Button variant="ghost" size="sm" onClick={() => void navigate({ to: "/login" })}>
          {t("admin.forgot.back")}
        </Button>
      </>
    );
  }
  return (
    <>
      <CardHeading title={t("admin.reset.title")} lead={t("admin.reset.lead")} />
      <Form form={form} onSubmit={submit}>
        <NewPasswordFields name="newPassword" label={t("admin.password.new")} />
        <FormError />
        <FormSubmit size="lg">{t("admin.reset.save")}</FormSubmit>
      </Form>
    </>
  );
}
