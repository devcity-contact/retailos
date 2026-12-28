// A-84 Receipts & templates (ADMA-09): for someone who may change the shop's settings in every
// branch, as PUT /api/v1/tenant/settings requires (ADMA-04).
import { createFileRoute } from "@tanstack/react-router";
import { requirePermission } from "../../../auth/guard";
import { ReceiptsPage } from "../../../receipts/ReceiptsPage";

export const Route = createFileRoute("/_app/settings/receipts")({
  staticData: { titleKey: "admin.nav.receipts" },
  beforeLoad: ({ context }) =>
    requirePermission(context.auth, { anyOf: ["tenant.settings"], where: "all" }),
  component: ReceiptsPage,
});
