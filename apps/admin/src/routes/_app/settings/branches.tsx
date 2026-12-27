// A-81 Branches & registers (ADMA-06): for someone who may list the branches, as GET
// /api/v1/branches checks: tenant.settings in every branch, or device.manage in some (ADMA-04).
import { createFileRoute } from "@tanstack/react-router";
import { requirePermission } from "../../../auth/guard";
import { BranchesPage } from "../../../branches/BranchesPage";
import { BRANCHES_PAGE } from "../../../shell/nav";

export const Route = createFileRoute("/_app/settings/branches")({
  staticData: { titleKey: "admin.nav.branches" },
  beforeLoad: ({ context }) => requirePermission(context.auth, BRANCHES_PAGE),
  component: BranchesPage,
});
