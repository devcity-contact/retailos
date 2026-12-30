// A-22 Categories & brands (CATL-01): for someone who may read the catalog, as GET
// /api/v1/categories checks: catalog.edit or price.edit in some branch.
import { createFileRoute } from "@tanstack/react-router";
import { requirePermission } from "../../../auth/guard";
import { CategoriesPage } from "../../../catalog/CategoriesPage";
import { CATALOG_PAGE } from "../../../shell/nav";

export const Route = createFileRoute("/_app/products/categories")({
  staticData: { titleKey: "admin.catalog.title" },
  beforeLoad: ({ context }) => requirePermission(context.auth, CATALOG_PAGE),
  component: CategoriesPage,
});
