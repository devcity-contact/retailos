// A-05 Onboarding wizard (ADMA-03): full screen, outside the shell, for someone signed in.
import { createFileRoute, redirect } from "@tanstack/react-router";
import { Wizard } from "../onboarding/Wizard";

export const Route = createFileRoute("/onboarding")({
  beforeLoad: ({ context, location }) => {
    if (context.auth.state.status !== "signedIn") {
      throw redirect({ to: "/login", search: { redirect: location.href } });
    }
  },
  component: Wizard,
});
