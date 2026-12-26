// Who is signed in, for tests that render pages without a server (ADMA-01).
import type { Auth, AuthState } from "./AuthProvider";
import type { Profile } from "./session";

export const sampleProfile: Profile = {
  id: "0193f6c2-0000-7000-8000-000000000001",
  fullName: "Sachini Kumari",
  email: "sachini@example.lk",
  tenantId: "0193f6c2-0000-7000-8000-0000000000aa",
  branches: [
    { id: "0193f6c2-0000-7000-8000-0000000000b1", code: "CMB01", name: "Colombo 03" },
    { id: "0193f6c2-0000-7000-8000-0000000000b2", code: "KDY01", name: "Kandy" },
    { id: "0193f6c2-0000-7000-8000-0000000000b3", code: "GAL01", name: "Galle" },
  ],
  // As sign-in's own answer gives it: GET /api/v1/me adds the roles and permissions (ADMA-04).
  roles: [],
  permissions: [],
};

/** Every permission the server knows (GET /api/v1/me's enum), for a made-up owner. */
export const ALL_PERMISSIONS = [
  "sale.create",
  "sale.discount.within_limit",
  "sale.discount.override",
  "sale.void_open",
  "refund.create.within_limit",
  "refund.create.above_limit",
  "price.override_at_till",
  "cash.drawer.no_sale",
  "shift.open_close",
  "shift.review_variance",
  "exception.resolve",
  "stock.receive",
  "stock.adjust",
  "batch.block",
  "catalog.edit",
  "price.edit",
  "customer.edit",
  "customer.credit.manage",
  "report.view",
  "report.view_profit",
  "tax.documents.view",
  "tax.documents.issue",
  "user.manage",
  "device.manage",
  "tenant.settings",
  "tenant.modules",
  "audit.view",
] as const;

/** The sample person as GET /api/v1/me gives an owner: Owner in every branch, every permission. */
export const ownerProfile: Profile = {
  ...sampleProfile,
  roles: [{ id: "0193f6c2-0000-7000-8000-0000000000r1", name: "Owner", branchId: null }],
  permissions: ALL_PERMISSIONS.map((permission) => ({
    permission,
    allBranches: true,
    branchIds: [],
  })),
};

/** The sample person holding only these permissions, in every branch. */
export function profileWith(...permissions: string[]): Profile {
  return {
    ...sampleProfile,
    permissions: permissions.map((permission) => ({
      permission,
      allBranches: true,
      branchIds: [],
    })),
  };
}

/** An Auth in the given state whose actions do nothing; an owner by default. */
export function fakeAuth(
  state: AuthState = { status: "signedIn", profile: ownerProfile },
  overrides: Partial<Auth> = {},
): Auth {
  return {
    state,
    signedIn: () => Promise.resolve(),
    signOut: () => Promise.resolve(),
    pendingSetup: null,
    setPendingSetup: () => undefined,
    notice: null,
    setNotice: () => undefined,
    ...overrides,
  };
}
