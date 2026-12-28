// What the onboarding wizard reads and saves (ADMA-03, A-05). Each step saves its data through the
// endpoint that owns it, so that endpoint's rules apply once, then records itself as done or
// skipped in the progress (BIZ-04).
import type { ApiComponents } from "@retailos/api-client";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { api } from "../auth/api";

export type Progress = ApiComponents["schemas"]["OnboardingView"];
export type Tenant = ApiComponents["schemas"]["BusinessProfileView"];
export type Branch = ApiComponents["schemas"]["ShopBranchView"];

/** The steps in order, as the server lists them. */
export const STEPS = ["BUSINESS", "TAX", "BRANCH", "REGISTER", "PRODUCTS", "STAFF"] as const;
export type Step = (typeof STEPS)[number];

export const keys = {
  progress: ["onboarding"] as const,
  tenant: ["tenant"] as const,
  branches: ["branches"] as const,
  registers: (branchId: string) => ["branches", branchId, "registers"] as const,
  roles: ["roles"] as const,
};

/** An If-Match header for what was read (CORE-07): the server's ETag is the version in quotes. */
export const ifMatch = (version: number | undefined) => `"${version ?? 0}"`;

export function useProgress({ enabled = true }: { enabled?: boolean } = {}) {
  return useQuery({
    queryKey: keys.progress,
    enabled,
    queryFn: async () => (await api.GET("/api/v1/onboarding")).data ?? null,
    retry: false,
  });
}

export function useTenant() {
  return useQuery({
    queryKey: keys.tenant,
    queryFn: async () => (await api.GET("/api/v1/tenant")).data ?? null,
  });
}

export function useBranches({ enabled = true }: { enabled?: boolean } = {}) {
  return useQuery({
    queryKey: keys.branches,
    enabled,
    queryFn: async () => (await api.GET("/api/v1/branches")).data ?? [],
  });
}

/** Records a step as done or skipped and keeps the answer, which says what is next. */
export function useRecordStep() {
  const queryClient = useQueryClient();
  return async (step: Step, status: "DONE" | "SKIPPED") => {
    const { data } = await api.PUT("/api/v1/onboarding/{step}", {
      params: { path: { step } },
      body: { status },
    });
    if (data) queryClient.setQueryData(keys.progress, data);
    return data ?? null;
  };
}

/** The tenant's profile with the fields a step changes, keeping the others as they are. */
export async function saveTenant(
  tenant: Tenant,
  change: { name?: string; phone?: string; address?: string; vatNumber?: string },
): Promise<Tenant | null> {
  const { data } = await api.PUT("/api/v1/tenant", {
    params: { header: { "If-Match": ifMatch(tenant.version) } },
    body: {
      name: change.name ?? tenant.name ?? "",
      phone: change.phone ?? tenant.phone ?? "",
      address: change.address ?? tenant.address ?? "",
      vatNumber: change.vatNumber ?? tenant.vatNumber ?? "",
    },
  });
  return data ?? null;
}
