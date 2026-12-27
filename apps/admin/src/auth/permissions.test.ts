// What the admin app lets someone see (ADMA-04): the same reading of permissions as the server's
// BranchPermissionEvaluator, "any" branch, "all" of them, or one.
import { describe, expect, it } from "vitest";
import { requirePermission } from "./guard";
import { ForbiddenError, holds, meets, permissionsOf, type HeldPermission } from "./permissions";
import { fakeAuth, profileWith, sampleProfile } from "./testing";

const KANDY = "0193f6c2-0000-7000-8000-0000000000b2";
const GALLE = "0193f6c2-0000-7000-8000-0000000000b3";

const held: HeldPermission[] = [
  { permission: "tenant.settings", allBranches: true, branchIds: [] },
  { permission: "user.manage", allBranches: false, branchIds: [KANDY] },
];

describe("holds", () => {
  it("counts a permission for every branch anywhere", () => {
    expect(holds(held, "tenant.settings", "all")).toBe(true);
    expect(holds(held, "tenant.settings", { branchId: GALLE })).toBe(true);
  });

  it("counts one held in some branches there, and in any branch, but not in all", () => {
    expect(holds(held, "user.manage")).toBe(true);
    expect(holds(held, "user.manage", { branchId: KANDY })).toBe(true);
    expect(holds(held, "user.manage", { branchId: GALLE })).toBe(false);
    expect(holds(held, "user.manage", "all")).toBe(false);
  });

  it("counts nothing that isn't held", () => {
    expect(holds(held, "audit.view")).toBe(false);
  });
});

describe("meets", () => {
  it("needs any one of the permissions, where asked; nothing needed is always met", () => {
    expect(meets(held, { anyOf: ["audit.view", "user.manage"] })).toBe(true);
    expect(meets(held, { anyOf: ["audit.view", "user.manage"], where: "all" })).toBe(false);
    expect(meets(held, undefined)).toBe(true);
  });

  it("takes a list as any one of its requirements (A-81)", () => {
    const branchesPage = [
      { anyOf: ["device.manage"] },
      { anyOf: ["user.manage"], where: "all" },
    ] as const;
    expect(meets(held, branchesPage)).toBe(false);
    expect(meets(held, [...branchesPage, { anyOf: ["tenant.settings"], where: "all" }])).toBe(true);
    expect(permissionsOf(branchesPage)).toEqual(["device.manage", "user.manage"]);
  });
});

describe("requirePermission", () => {
  it("lets someone with the permission through", () => {
    const auth = fakeAuth({ status: "signedIn", profile: profileWith("user.manage") });

    expect(() => requirePermission(auth, { anyOf: ["user.manage"] })).not.toThrow();
  });

  it("stops anyone else, saying what the page needs", () => {
    const auth = fakeAuth({ status: "signedIn", profile: sampleProfile });

    expect(() => requirePermission(auth, { anyOf: ["user.manage"] })).toThrow(ForbiddenError);
    expect(() =>
      requirePermission(fakeAuth({ status: "signedOut" }), { anyOf: ["user.manage"] }),
    ).toThrow("Needs user.manage");
  });
});
