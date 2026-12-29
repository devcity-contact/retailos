// A-03 Forgot password (ADMA-02, ../Doc/ui-screens.html; prototype #login): ask for a link to set a
// new password (POST /api/v1/auth/password-reset, AUTN-14). The answer is the same whether or not
// the e-mail has an account, so nobody can use this page to find out who has one.
import { useTranslation } from "@retailos/i18n";
import { Button, Form, FormError, FormSubmit, FormTextField, useZodForm } from "@retailos/ui";
import { createFileRoute, useNavigate } from "@tanstack/react-router";
import { useState } from "react";
import { z } from "zod";
import { publicApi } from "../../auth/api";
import { CardHeading, LocalMailbox, Notice } from "../../auth/parts";

export const Route = createFileRoute("/_auth/forgot-password")({
  component: ForgotPasswordPage,
});

function ForgotPasswordPage() {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const [sentTo, setSentTo] = useState<string | null>(null);
  const form = useZodForm(z.object({ email: z.string().trim().pipe(z.email()) }), {
    defaultValues: { email: "" },
    // Checked on Send, so an error doesn't move "Back to sign-in" away from a click.
    mode: "onSubmit",
  });
  const back = (
    <Button variant="ghost" size="sm" onClick={() => void navigate({ to: "/login" })}>
      {t("admin.forgot.back")}
    </Button>
  );

  async function submit({ email }: { email: string }) {
    await publicApi.POST("/api/v1/auth/password-reset", { body: { email } });
    setSentTo(email);
  }

  if (sentTo) {
    return (
      <>
        <CardHeading
          title={t("admin.forgot.sentTitle")}
          lead={t("admin.forgot.sentLead", { email: sentTo })}
        />
        <Notice>{t("admin.forgot.sameAnswer")}</Notice>
        <LocalMailbox />
        <Button variant="primary" size="lg" onClick={() => void navigate({ to: "/login" })}>
          {t("admin.forgot.back")}
        </Button>
      </>
    );
  }
  return (
    <>
      <CardHeading title={t("admin.forgot.title")} lead={t("admin.forgot.lead")} />
      <Form form={form} onSubmit={submit}>
        <FormTextField
          name="email"
          label={t("admin.signIn.email")}
          type="email"
          autoComplete="username"
          inputMode="email"
          autoFocus
        />
        <FormError />
        <FormSubmit size="lg">{t("admin.forgot.send")}</FormSubmit>
      </Form>
      {back}
    </>
  );
}
