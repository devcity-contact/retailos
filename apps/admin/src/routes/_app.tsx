// Every signed-in page sits inside the admin shell (WEB-06). Pages outside it, such as sign-in
// (A-01, routes/_auth) and the dev gallery, are routes next to this one. `?branch=` picks the branch the pages
// show; it is kept on every link inside the shell.
import { createFileRoute, redirect, retainSearchParams } from "@tanstack/react-router";
import { z } from "zod";
import { AppShell } from "../shell/AppShell";

const searchSchema = z.object({
  /** A branch code such as CMB01; absent means all branches. */
  branch: z.string().optional(),
});

export const Route = createFileRoute("/_app")({
  // Only for someone signed in; anyone else signs in first and comes back here (ADMA-01).
  beforeLoad: ({ context, location }) => {
    if (context.auth.state.status !== "signedIn") {
      throw redirect({ to: "/login", search: { redirect: location.href } });
    }
  },
  validateSearch: searchSchema,
  search: { middlewares: [retainSearchParams(["branch"])] },
  component: AppShell,
});
