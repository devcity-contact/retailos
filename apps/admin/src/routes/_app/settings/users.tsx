// A-82 Staff: users & roles (ADMA-07): for someone who manages users in some branch, as every
// /api/v1/users endpoint checks (ADMA-04); the server limits a branch manager to their branches.
import { createFileRoute } from "@tanstack/react-router";
import { requirePermission } from "../../../auth/guard";
import { StaffPage } from "../../../staff/StaffPage";

export const Route = createFileRoute("/_app/settings/users")({
  staticData: { titleKey: "admin.nav.staff" },
  beforeLoad: ({ context }) => requirePermission(context.auth, { anyOf: ["user.manage"] }),
  component: StaffPage,
});
