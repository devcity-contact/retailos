// A-21 Product editor (CATL-03): for someone who may read the products; read-only without
// catalog.edit.
import { createFileRoute } from "@tanstack/react-router";
import { requirePermission } from "../../../auth/guard";
import { ProductPage } from "../../../catalog/ProductEditor";
import { PRODUCTS_PAGE } from "../../../shell/nav";

export const Route = createFileRoute("/_app/products/$productId")({
  staticData: { titleKey: "admin.products.editor" },
  beforeLoad: ({ context }) => requirePermission(context.auth, PRODUCTS_PAGE),
  component: function ProductRoute() {
    const { productId } = Route.useParams();
    return <ProductPage productId={productId} />;
  },
});
