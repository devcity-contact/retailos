// A-05, its first page: a new shop signs itself up (ADMA-03; POST /api/v1/signup, BIZ-01). The
// shop, its first branch and its owner are made in one go, on a 30-day trial; the owner confirms
// the e-mail address from a link before signing in. The e-mail comes in the language picked here.
import { useTranslation } from "@retailos/i18n";
import { Button, Form, FormError, FormSubmit, FormTextField, useZodForm } from "@retailos/ui";
import { createFileRoute, useNavigate } from "@tanstack/react-router";
import { useState } from "react";
import { z } from "zod";
import { publicApi } from "../../auth/api";
import {
  CardHeading,
  LocalMailbox,
  NewPasswordFields,
  newPassword,
  Notice,
  typedTwice,
} from "../../auth/parts";

export const Route = createFileRoute("/_auth/signup")({
  component: SignUpPage,
});

/** A branch code (BIZ-01, DEVC-01): 2 to 12 capitals and digits, part of every receipt number. */
const BRANCH_CODE = /^[A-Z0-9]{2,12}$/;

interface SignUpValues {
  businessName: string;
  ownerName: string;
  email: string;
  password: string;
  repeat: string;
  branchName: string;
  /** Empty: MAIN. */
  branchCode: string;
}

function SignUpPage() {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const [sentTo, setSentTo] = useState<string | null>(null);
  const form = useZodForm(
    z
      .object({
        businessName: z.string().trim().min(1).max(200),
        ownerName: z.string().trim().min(1).max(200),
        email: z.string().trim().pipe(z.email()),
        password: newPassword(),
        repeat: z.string(),
        branchName: z.string().trim().min(1).max(200),
        branchCode: z
          .string()
          .trim()
          .transform((code) => code.toUpperCase())
          .pipe(
            z.union([z.literal(""), z.string().regex(BRANCH_CODE, t("admin.signUp.codeRule"))]),
          ),
      })
      .refine((v) => v.password === v.repeat, typedTwice(t("admin.password.mismatch"))),
    {
      defaultValues: {
        businessName: "",
        ownerName: "",
        email: "",
        password: "",
        repeat: "",
        branchName: "",
        branchCode: "",
      },
      mode: "onSubmit",
    },
  );

  async function submit(values: SignUpValues) {
    const { businessName, ownerName, email, password, branchName, branchCode } = values;
    await publicApi.POST("/api/v1/signup", {
      // Without a code the server names the branch MAIN.
      body: {
        businessName,
        ownerName,
        email,
        password,
        branchName,
        ...(branchCode ? { branchCode } : {}),
      },
    });
    setSentTo(email);
  }

  if (sentTo) {
    return (
      <>
        <CardHeading
          title={t("admin.signUp.sentTitle")}
          lead={t("admin.signUp.sentLead", { email: sentTo })}
        />
        <Notice>{t("admin.signUp.sentNote")}</Notice>
        <LocalMailbox />
        <Button variant="primary" size="lg" onClick={() => void navigate({ to: "/login" })}>
          {t("admin.forgot.back")}
        </Button>
      </>
    );
  }
  return (
    <>
      <CardHeading title={t("admin.signUp.title")} lead={t("admin.signUp.lead")} />
      <Form form={form} onSubmit={submit}>
        <FormTextField name="businessName" label={t("admin.signUp.businessName")} autoFocus />
        <FormTextField name="ownerName" label={t("admin.signUp.ownerName")} autoComplete="name" />
        <FormTextField
          name="email"
          label={t("admin.signIn.email")}
          type="email"
          autoComplete="username"
          inputMode="email"
        />
        <NewPasswordFields name="password" label={t("admin.password.choose")} focus={false} />
        <FormTextField
          name="branchName"
          label={t("admin.signUp.branchName")}
          hint={t("admin.signUp.branchNameHint")}
        />
        <FormTextField
          name="branchCode"
          label={t("admin.signUp.branchCode")}
          hint={t("admin.signUp.branchCodeHint")}
          autoCapitalize="characters"
          maxLength={12}
        />
        <FormError />
        <FormSubmit size="lg">{t("admin.signUp.create")}</FormSubmit>
      </Form>
      <Button variant="ghost" size="sm" onClick={() => void navigate({ to: "/login" })}>
        {t("admin.signUp.haveAccount")}
      </Button>
    </>
  );
}
