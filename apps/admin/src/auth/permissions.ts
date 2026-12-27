// What the signed-in person may do, for showing only the menus and pages they can use (ADMA-04).
// It mirrors the server's own checks (BranchPermissionEvaluator), which still decide every request:
// hiding a menu is for the person's sake, never the protection.
import type { ApiComponents } from "@retailos/api-client";

export type Permission = NonNullable<ApiComponents["schemas"]["MyPermissionView"]["permission"]>;

/** Where a permission must hold: in some branch, in every branch, or in this branch (its id). */
export type Where = "any" | "all" | { branchId: string };

export interface HeldPermission {
  /** A Permission; any other key the server sends (a newer one) is simply never asked for. */
  permission: string;
  allBranches: boolean;
  branchIds: string[];
}

/** Whether the permissions include this one, where asked. */
export function holds(
  held: readonly HeldPermission[],
  permission: Permission,
  where: Where = "any",
) {
  const grant = held.find((p) => p.permission === permission);
  if (!grant) return false;
  if (grant.allBranches) return true;
  if (where === "all") return false;
  if (where === "any") return grant.branchIds.length > 0;
  return grant.branchIds.includes(where.branchId);
}

/** What a menu item or a page needs: any one of these permissions, where asked. */
export interface Requirement {
  anyOf: readonly Permission[];
  where?: Where;
}

/**
 * A requirement, or a list meeting any one of which is enough: e.g. A-81 is for someone with
 * tenant.settings in every branch or device.manage in some branch, as GET /api/v1/branches checks.
 */
export type Needs = Requirement | readonly Requirement[];

const listOf = (needs: Needs): readonly Requirement[] => ("anyOf" in needs ? [needs] : needs);

export function meets(held: readonly HeldPermission[], needs: Needs | undefined) {
  return (
    !needs ||
    listOf(needs).some((requirement) =>
      requirement.anyOf.some((permission) => holds(held, permission, requirement.where ?? "any")),
    )
  );
}

/** The permissions a need names, each once, for "Needs … or …". */
export function permissionsOf(needs: Needs): Permission[] {
  return [...new Set(listOf(needs).flatMap((requirement) => requirement.anyOf))];
}

/** Thrown by a page someone may not use (requirePermission); the router shows "Not for you". */
export class ForbiddenError extends Error {
  readonly needs: Needs;

  constructor(needs: Needs) {
    super(`Needs ${permissionsOf(needs).join(" or ")}`);
    this.name = "ForbiddenError";
    this.needs = needs;
  }
}
