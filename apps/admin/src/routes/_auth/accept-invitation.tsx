// A-03 Accept an invitation (ADMA-02, ../Doc/ui-screens.html; prototype #login): the page the
// invitation e-mail links to, /accept-invitation#token=…. The invited person chooses their first
// password (POST /api/v1/auth/invitations/accept, AUTN-15), then signs in; a role that needs
// two-step sign-in sets it up at that first sign-in.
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

/** The link was used, replaced by a newer invitation, or has expired. */
const LINK_INVALID = "AUTH-009";

export const Route = createFileRoute("/_auth/accept-invitation")({
  component: AcceptInvitationPage,
});

function AcceptInvitationPage() {
  const { t } = useTranslation();
  const auth = useAuth();
  const navigate = useNavigate();
  const token = useLinkToken();
  const [expired, setExpired] = useState(!token);
  const form = useZodForm(
    z
      .object({ password: newPassword(), repeat: z.string() })
      .refine((v) => v.password === v.repeat, typedTwice(t("admin.password.mismatch"))),
    { defaultValues: { password: "", repeat: "" } },
  );

  async function submit({ password }: { password: string }) {
    try {
      await publicApi.POST("/api/v1/auth/invitations/accept", {
        body: { token: token ?? "", password },
      });
    } catch (error) {
      if (error instanceof ApiError && error.problem.code === LINK_INVALID) {
        setExpired(true);
        return;
      }
      throw error;
    }
    // Someone else signed in on this browser: the new account signs in next.
    if (auth.state.status === "signedIn") await auth.signOut();
    auth.setNotice({ kind: "invitationAccepted" });
    await navigate({ to: "/login" });
  }

  if (expired) {
    return (
      <>
        <CardHeading title={t("admin.reset.expiredTitle")} lead={t("admin.invite.expiredLead")} />
        <Button variant="ghost" size="sm" onClick={() => void navigate({ to: "/login" })}>
          {t("admin.forgot.back")}
        </Button>
      </>
    );
  }
  return (
    <>
      <CardHeading title={t("admin.invite.title")} lead={t("admin.invite.lead")} />
      <Form form={form} onSubmit={submit}>
        <NewPasswordFields name="password" label={t("admin.password.choose")} />
        <FormError />
        <FormSubmit size="lg">{t("admin.invite.accept")}</FormSubmit>
      </Form>
    </>
  );
}
