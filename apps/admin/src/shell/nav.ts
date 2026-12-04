// The admin sidebar (WEB-06): the prototype's five groups (../Doc/prototype/index.html#dashboard),
// covering the ten sections of the admin sitemap (../Doc/ui-screens.html#admin). Pages inside a
// section (categories and units under Products, price lists under Pricing …) open from that page.
// An item without `to` is a screen not built yet: it shows, dimmed, until its task adds the route.
import type { LinkProps } from "@tanstack/react-router";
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
}

export const NAV: { group: NavGroupKey; items: NavItem[] }[] = [
  {
    group: "main",
    items: [
      { key: "dashboard", icon: LayoutDashboard, screen: "A-10", to: "/" },
      { key: "sales", icon: ReceiptText, screen: "A-50" },
      { key: "returns", icon: Undo2, screen: "A-52" },
      { key: "customers", icon: Users, screen: "A-60" },
    ],
  },
  {
    group: "inventory",
    items: [
      { key: "products", icon: Package, screen: "A-20" },
      { key: "stock", icon: Warehouse, screen: "A-40" },
      { key: "receiving", icon: Truck, screen: "A-42" },
      { key: "expiry", icon: CalendarClock, screen: "A-45" },
    ],
  },
  {
    group: "finance",
    items: [
      { key: "cash", icon: Wallet, screen: "A-55" },
      { key: "exceptions", icon: TriangleAlert, screen: "A-53" },
      { key: "reports", icon: ChartColumn, screen: "A-70" },
      { key: "tax", icon: Landmark, screen: "A-65" },
    ],
  },
  {
    group: "management",
    items: [
      { key: "suppliers", icon: Store, screen: "A-48" },
      { key: "pricing", icon: Tag, screen: "A-30" },
      { key: "staff", icon: UserCog, screen: "A-82" },
    ],
  },
  {
    group: "setup",
    items: [
      { key: "business", icon: Building2, screen: "A-80" },
      { key: "branches", icon: MonitorSmartphone, screen: "A-81" },
      { key: "receipts", icon: Printer, screen: "A-84" },
      { key: "audit", icon: ScrollText, screen: "A-87" },
    ],
  },
];
