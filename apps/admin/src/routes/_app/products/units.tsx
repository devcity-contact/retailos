// A-24 Units (CATL-02): for someone who may read the units, as GET /api/v1/units checks:
// catalog.edit, price.edit or stock.receive in some branch.
import { createFileRoute } from "@tanstack/react-router";
import { requirePermission } from "../../../auth/guard";
import { UnitsPage } from "../../../catalog/UnitsPage";
import { UNITS_PAGE } from "../../../shell/nav";

export const Route = createFileRoute("/_app/products/units")({
  staticData: { titleKey: "admin.units.title" },
  beforeLoad: ({ context }) => requirePermission(context.auth, UNITS_PAGE),
  component: UnitsPage,
});
