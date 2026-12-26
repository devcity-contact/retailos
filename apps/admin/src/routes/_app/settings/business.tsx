// A-80 Business profile (ADMA-05): for someone who may change the shop's settings in every
// branch, as PUT /api/v1/tenant requires (ADMA-04).
import { createFileRoute } from "@tanstack/react-router";
import { requirePermission } from "../../../auth/guard";
import { BusinessPage } from "../../../business/BusinessPage";

export const Route = createFileRoute("/_app/settings/business")({
  staticData: { titleKey: "admin.nav.business" },
  beforeLoad: ({ context }) =>
    requirePermission(context.auth, { anyOf: ["tenant.settings"], where: "all" }),
  component: BusinessPage,
});
