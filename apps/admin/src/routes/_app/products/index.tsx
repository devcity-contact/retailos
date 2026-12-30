// A-20 Products (CATL-03): for someone who may read the products, as GET /api/v1/products checks:
// catalog.edit, price.edit or stock.receive in some branch.
import { createFileRoute } from "@tanstack/react-router";
import { requirePermission } from "../../../auth/guard";
import { ProductsPage } from "../../../catalog/ProductsPage";
import { PRODUCTS_PAGE } from "../../../shell/nav";

export const Route = createFileRoute("/_app/products/")({
  staticData: { titleKey: "admin.products.title" },
  beforeLoad: ({ context }) => requirePermission(context.auth, PRODUCTS_PAGE),
  component: ProductsPage,
});
