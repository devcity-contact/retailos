// A-87 Audit log (ADMA-10): for someone who may see the whole shop's log, as GET /api/v1/audit
// requires (audit.view in every branch, ADMA-04).
import { createFileRoute } from "@tanstack/react-router";
import { AuditPage } from "../../../audit/AuditPage";
import { requirePermission } from "../../../auth/guard";

export const Route = createFileRoute("/_app/settings/audit")({
  staticData: { titleKey: "admin.nav.audit" },
  beforeLoad: ({ context }) =>
    requirePermission(context.auth, { anyOf: ["audit.view"], where: "all" }),
  component: AuditPage,
});
