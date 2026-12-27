// What the Staff page reads and changes (ADMA-07, A-82): the shop's people with their roles
// (AUTZ-07), its roles (AUTZ-02) and the permissions a role can hold (AUTZ-01).
import type { ApiComponents } from "@retailos/api-client";
import { useInfiniteQuery, useQuery } from "@tanstack/react-query";
import { api } from "../auth/api";
import { ifMatch, keys } from "../onboarding/api";

export type User = ApiComponents["schemas"]["UserAccountView"];
export type UserStatus = NonNullable<User["status"]>;
export type Role = ApiComponents["schemas"]["RoleView"];
export type PermissionInfo = ApiComponents["schemas"]["PermissionView"];
export type Area = NonNullable<PermissionInfo["area"]>;
export type RolePermission = NonNullable<Role["permissions"]>[number];

/** A role held in one branch, or in every branch (no branchId). */
export interface Grant {
  roleId: string;
  branchId?: string;
}

export const STATUSES = ["INVITED", "ACTIVE", "DEACTIVATED"] as const;
export const AREAS = [
  "SALES",
  "CASH",
  "STOCK",
  "CATALOG",
  "CUSTOMERS",
  "REPORTS",
  "TAX",
  "ADMIN",
] as const;

/** A register PIN as the server takes it (AUTN-11); it refuses easy ones itself. */
export const PIN = /^\d{4,6}$/;

const PAGE = 50;

export const usersKey = ["users"] as const;

export function useUsers(filter: { q: string; status: UserStatus | "" }) {
  return useInfiniteQuery({
    queryKey: [...usersKey, filter],
    initialPageParam: undefined as string | undefined,
    queryFn: async ({ pageParam }) =>
      (
        await api.GET("/api/v1/users", {
          params: {
            query: {
              limit: PAGE,
              sort: "fullName",
              ...(filter.q ? { q: filter.q } : {}),
              ...(filter.status ? { status: filter.status } : {}),
              ...(pageParam ? { cursor: pageParam } : {}),
            },
          },
        })
      ).data ?? { items: [], last: true },
    getNextPageParam: (page) => (page.last ? undefined : page.nextCursor),
  });
}

export function useRoles() {
  return useQuery({
    queryKey: keys.roles,
    queryFn: async () => (await api.GET("/api/v1/roles")).data ?? [],
  });
}

/** Every permission with its area and a description in the person's language. */
export function usePermissions(language: string) {
  return useQuery({
    queryKey: ["permissions", language],
    queryFn: async () => (await api.GET("/api/v1/permissions")).data ?? [],
  });
}

export async function addUser(user: {
  fullName: string;
  email: string;
  language: string;
  roles: Grant[];
}): Promise<User | null> {
  const { data } = await api.POST("/api/v1/users", {
    body: {
      fullName: user.fullName,
      language: user.language,
      roles: user.roles,
      ...(user.email ? { email: user.email } : {}),
    },
  });
  return data ?? null;
}

/** Saves a person's name and their whole set of roles, from the version read (CORE-07). */
export async function saveUser(
  user: User,
  change: { fullName: string; roles: Grant[] },
): Promise<User | null> {
  const { data } = await api.PUT("/api/v1/users/{id}", {
    params: { path: { id: user.id ?? "" }, header: { "If-Match": ifMatch(user.version) } },
    body: change,
  });
  return data ?? null;
}

/** A new register PIN; it goes to the server only and is never kept here. */
export async function setPin(user: User, pin: string) {
  await api.PUT("/api/v1/users/{id}/pin", {
    params: { path: { id: user.id ?? "" } },
    body: { pin },
  });
}

export async function deactivate(user: User) {
  await api.POST("/api/v1/users/{id}/deactivate", { params: { path: { id: user.id ?? "" } } });
}

export async function saveRole(
  role: Role | null,
  change: { name: string; permissions: RolePermission[] },
): Promise<Role | null> {
  if (!role) {
    const { data } = await api.POST("/api/v1/roles", { body: change });
    return data ?? null;
  }
  const { data } = await api.PUT("/api/v1/roles/{id}", {
    params: { path: { id: role.id ?? "" }, header: { "If-Match": ifMatch(role.version) } },
    body: change,
  });
  return data ?? null;
}
