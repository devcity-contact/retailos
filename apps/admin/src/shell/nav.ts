// The admin sidebar (WEB-06): the prototype's five groups (../Doc/prototype/index.html#dashboard),
// covering the ten sections of the admin sitemap (../Doc/ui-screens.html#admin). Pages inside a
// section (categories and units under Products, price lists under Pricing …) open from that page.
// An item without `to` is a screen not built yet: it shows, dimmed, until its task adds the route.
// Each item shows only to someone holding what it `needs` (ADMA-04, ../Doc/ui-screens.html#menu-access).
import type { LinkProps } from "@tanstack/react-router";
import type { Needs } from "../auth/permissions";
import {
  Building2,
  CalendarClock,
  ChartColumn,
  Landmark,
  LayoutDashboard,
  MonitorSmartphone,
  Package,
  Printer,
  ReceiptText,
  ScrollText,
  Store,
  Tag,
  TriangleAlert,
  Truck,
  Undo2,
  UserCog,
  Users,
  Wallet,
  Warehouse,
  type LucideIcon,
} from "lucide-react";

export type NavGroupKey = "main" | "inventory" | "finance" | "management" | "setup";

export type NavItemKey =
  | "dashboard"
  | "sales"
  | "returns"
  | "customers"
  | "products"
  | "stock"
  | "receiving"
  | "expiry"
  | "cash"
  | "exceptions"
  | "reports"
  | "tax"
  | "suppliers"
  | "pricing"
  | "staff"
  | "business"
  | "branches"
  | "receipts"
  | "audit";

export interface NavItem {
  key: NavItemKey;
  icon: LucideIcon;
  /** The screen ID in ../Doc/ui-screens.html. */
  screen: string;
  to?: LinkProps["to"];
  /**
   * What the person needs for the item to show (ADMA-04): a permission the page is for, in some
   * branch unless `where` says. None: everyone signed in. The page itself checks again
   * (requirePermission), and the server checks every request.
   */
  needs?: Needs;
}

/** A-81: whoever may list the branches (GET /api/v1/branches). */
export const BRANCHES_PAGE: Needs = [
  { anyOf: ["tenant.settings"], where: "all" },
  { anyOf: ["device.manage"] },
];

/** A-22: whoever may change, or price, the categories and brands; receivers read them in lists. */
export const CATALOG_PAGE: Needs = { anyOf: ["catalog.edit", "price.edit"] };

/** A-20, A-24: whoever may read the products and units (GET /api/v1/products, /units). */
export const PRODUCTS_PAGE: Needs = { anyOf: ["catalog.edit", "price.edit", "stock.receive"] };

/** A-24: as A-20; receiving converts packs too. */
export const UNITS_PAGE: Needs = PRODUCTS_PAGE;

export const NAV: { group: NavGroupKey; items: NavItem[] }[] = [
  {
    group: "main",
    items: [
      { key: "dashboard", icon: LayoutDashboard, screen: "A-10", to: "/" },
      { key: "sales", icon: ReceiptText, screen: "A-50", needs: { anyOf: ["report.view"] } },
      {
        key: "returns",
        icon: Undo2,
        screen: "A-52",
        needs: { anyOf: ["report.view", "refund.create.above_limit"] },
      },
      {
        key: "customers",
        icon: Users,
        screen: "A-60",
        needs: { anyOf: ["customer.edit", "customer.credit.manage"] },
      },
    ],
  },
  {
    group: "inventory",
    items: [
      {
        key: "products",
        icon: Package,
        screen: "A-20",
        to: "/products",
        needs: PRODUCTS_PAGE,
      },
      {
        key: "stock",
        icon: Warehouse,
        screen: "A-40",
        needs: { anyOf: ["stock.adjust", "stock.receive", "report.view"] },
      },
      { key: "receiving", icon: Truck, screen: "A-42", needs: { anyOf: ["stock.receive"] } },
      {
        key: "expiry",
        icon: CalendarClock,
        screen: "A-45",
        needs: { anyOf: ["stock.adjust", "batch.block"] },
      },
    ],
  },
  {
    group: "finance",
    items: [
      { key: "cash", icon: Wallet, screen: "A-55", needs: { anyOf: ["shift.review_variance"] } },
      {
        key: "exceptions",
        icon: TriangleAlert,
        screen: "A-53",
        needs: { anyOf: ["exception.resolve"] },
      },
      { key: "reports", icon: ChartColumn, screen: "A-70", needs: { anyOf: ["report.view"] } },
      { key: "tax", icon: Landmark, screen: "A-65", needs: { anyOf: ["tax.documents.view"] } },
    ],
  },
  {
    group: "management",
    items: [
      { key: "suppliers", icon: Store, screen: "A-48", needs: { anyOf: ["stock.receive"] } },
      { key: "pricing", icon: Tag, screen: "A-30", needs: { anyOf: ["price.edit"] } },
      {
        key: "staff",
        icon: UserCog,
        screen: "A-82",
        to: "/settings/users",
        needs: { anyOf: ["user.manage"] },
      },
    ],
  },
  {
    group: "setup",
    items: [
      {
        key: "business",
        icon: Building2,
        screen: "A-80",
        to: "/settings/business",
        needs: { anyOf: ["tenant.settings"], where: "all" },
      },
      {
        key: "branches",
        icon: MonitorSmartphone,
        screen: "A-81",
        to: "/settings/branches",
        needs: BRANCHES_PAGE,
      },
      {
        key: "receipts",
        icon: Printer,
        screen: "A-84",
        to: "/settings/receipts",
        needs: { anyOf: ["tenant.settings"], where: "all" },
      },
      {
        key: "audit",
        icon: ScrollText,
        screen: "A-87",
        to: "/settings/audit",
        needs: { anyOf: ["audit.view"], where: "all" },
      },
    ],
  },
];
