// A-05 Onboarding wizard (ADMA-03): full screen, outside the shell, for someone signed in who may
// change the shop's settings in every branch (ADMA-04), as GET /api/v1/onboarding requires.
import { createFileRoute, redirect } from "@tanstack/react-router";
import { requirePermission } from "../auth/guard";
import { Wizard } from "../onboarding/Wizard";

export const Route = createFileRoute("/onboarding")({
  beforeLoad: ({ context, location }) => {
    if (context.auth.state.status !== "signedIn") {
      throw redirect({ to: "/login", search: { redirect: location.href } });
    }
    requirePermission(context.auth, { anyOf: ["tenant.settings"], where: "all" });
  },
  component: Wizard,
});
