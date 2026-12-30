// A-21 Product editor for a new product (CATL-03): only for someone who edits the catalog.
import { createFileRoute } from "@tanstack/react-router";
import { requirePermission } from "../../../auth/guard";
import { NewProductPage } from "../../../catalog/ProductEditor";

export const Route = createFileRoute("/_app/products/new")({
  staticData: { titleKey: "admin.products.new" },
  beforeLoad: ({ context }) => requirePermission(context.auth, { anyOf: ["catalog.edit"] }),
  component: NewProductPage,
});
