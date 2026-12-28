// What the Audit log page reads (ADMA-10, A-87): the shop's audit entries, newest first, a page at
// a time (AUDT-04). Read-only: entries can't be changed or deleted by anyone (INV-09).
import type { ApiComponents } from "@retailos/api-client";
import { useInfiniteQuery } from "@tanstack/react-query";
import { api } from "../auth/api";

export type Entry = ApiComponents["schemas"]["AuditEntryView"];

/** The areas the log records, as its `entity` (AuditEntry.of in the backend). */
export const AREAS = ["tenant", "branch", "register", "device", "app_user", "role"] as const;
export type Area = (typeof AREAS)[number];

/** The actions the backend records; any other shows as it is stored. */
export const ACTIONS = [
  "branch.changed",
  "branch.created",
  "device.enrolled",
  "device.locked",
  "device.unlocked",
  "email.confirmed",
  "enrollment_code.created",
  "invitation.accepted",
  "invitation.sent",
  "password.reset",
  "password_reset.sent",
  "pin.failed",
  "pin.locked_out",
  "pin.set",
  "receipt_settings.changed",
  "register.changed",
  "register.created",
  "role.changed",
  "role.created",
  "role_limits.changed",
  "session.ended",
  "session.reused",
  "sign_in.failed",
  "sign_in.succeeded",
  "tenant.changed",
  "tenant.created",
  "tenant.logo_changed",
  "tenant.module_disabled",
  "tenant.module_enabled",
  "tenant.status_changed",
  "two_step.recovery_code_used",
  "two_step.turned_on",
  "user.created",
  "user.deactivated",
  "user.renamed",
  "user.roles_changed",
] as const;
export type Action = (typeof ACTIONS)[number];

export const PERIODS = ["today", "7d", "30d", "all"] as const;
export type Period = (typeof PERIODS)[number];

/** The start of a period, from now; none for everything. */
export function startOf(period: Period, now = new Date()): string | undefined {
  if (period === "all") return undefined;
  const start = new Date(now);
  start.setHours(0, 0, 0, 0);
  if (period === "7d") start.setDate(start.getDate() - 6);
  if (period === "30d") start.setDate(start.getDate() - 29);
  return start.toISOString();
}

export interface AuditFilter {
  period: Period;
  area: Area | "";
  actorId: string;
}

export function useAudit(filter: AuditFilter) {
  return useInfiniteQuery({
    queryKey: ["audit", filter],
    initialPageParam: undefined as string | undefined,
    queryFn: async ({ pageParam }) => {
      const from = startOf(filter.period);
      return (
        (
          await api.GET("/api/v1/audit", {
            params: {
              query: {
                limit: 50,
                sort: "-recordedAt",
                ...(from ? { from } : {}),
                ...(filter.area ? { entity: filter.area } : {}),
                ...(filter.actorId ? { actorId: filter.actorId } : {}),
                ...(pageParam ? { cursor: pageParam } : {}),
              },
            },
          })
        ).data ?? { items: [], last: true }
      );
    },
    getNextPageParam: (page) => (page.last ? undefined : page.nextCursor),
    retry: false,
  });
}

/** What changed: each key whose value differs, before and after; a value that isn't an object is one change. */
export function changes(
  before: unknown,
  after: unknown,
): { key: string; before: string; after: string }[] {
  const show = (value: unknown) =>
    value === undefined || value === null
      ? "—"
      : typeof value === "string"
        ? value
        : JSON.stringify(value);
  const isObject = (value: unknown): value is Record<string, unknown> =>
    typeof value === "object" && value !== null && !Array.isArray(value);
  if (before === undefined && after === undefined) return [];
  if (!isObject(before) && !isObject(after)) {
    return [{ key: "", before: show(before), after: show(after) }];
  }
  const was = isObject(before) ? before : {};
  const now = isObject(after) ? after : {};
  return [...new Set([...Object.keys(was), ...Object.keys(now)])]
    .filter((key) => JSON.stringify(was[key]) !== JSON.stringify(now[key]))
    .map((key) => ({ key, before: show(was[key]), after: show(now[key]) }));
}
