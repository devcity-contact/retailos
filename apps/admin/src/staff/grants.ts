// Which roles the signed-in person may give, and where (AUTZ-03, ../Doc/security.html#rbac): they
// need user.manage wherever a role they add or take away applies, user.manage in every branch for
// a role over every branch, and every permission of the role there themselves. The page offers only
// those, so a refusal (403 AUTH-003) is rare; the server still checks every change.
import { holds, type HeldPermission, type Where } from "../auth/permissions";
import type { Grant, Role } from "./api";

/** "all" for every branch, else a branch id. */
export type Scope = string;
export const ALL: Scope = "all";

const where = (scope: Scope): Where => (scope === ALL ? "all" : { branchId: scope });

export const scopeOf = (grant: Grant): Scope => grant.branchId ?? ALL;
export const grantFor = (roleId: string, scope: Scope): Grant =>
  scope === ALL ? { roleId } : { roleId, branchId: scope };

/** Whether they may add or take away a role there. */
export function managesScope(held: readonly HeldPermission[], scope: Scope) {
  return holds(held, "user.manage", where(scope));
}

/** Whether they may give this role there. */
export function mayGive(held: readonly HeldPermission[], role: Role, scope: Scope) {
  return (
    managesScope(held, scope) &&
    (role.permissions ?? []).every((permission) => holds(held, permission, where(scope)))
  );
}

/** The places they may give roles: every branch first, then their branches. */
export function scopesFor(
  held: readonly HeldPermission[],
  branches: readonly { id: string }[],
): Scope[] {
  return [ALL, ...branches.map((branch) => branch.id)].filter((scope) => managesScope(held, scope));
}
