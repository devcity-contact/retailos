// What the Branches & registers page reads and changes (ADMA-06, A-81): the shop's branches and
// each branch's registers (DEVC-01), and a register's one-time enrollment code (DEVC-02). The
// branch list and its registers share their cache with the onboarding wizard (onboarding/api).
import type { ApiComponents } from "@retailos/api-client";
import { useQuery } from "@tanstack/react-query";
import { api } from "../auth/api";
import { ifMatch, keys, type Branch } from "../onboarding/api";

export type Register = ApiComponents["schemas"]["RegisterView"];
export type EnrollmentCode = ApiComponents["schemas"]["EnrollmentCodeView"];

/** A branch or register code as the server takes it: 2 to 12 capitals and digits. */
export const CODE = /^[A-Z0-9]{2,12}$/;

export function useRegisters(branchId: string | undefined) {
  return useQuery({
    queryKey: keys.registers(branchId ?? ""),
    enabled: Boolean(branchId),
    queryFn: async () =>
      (
        await api.GET("/api/v1/branches/{id}/registers", {
          params: { path: { id: branchId ?? "" } },
        })
      ).data ?? [],
  });
}

export async function addBranch(branch: {
  code: string;
  name: string;
  address: string;
  phone: string;
}): Promise<Branch | null> {
  const { data } = await api.POST("/api/v1/branches", { body: branch });
  return data ?? null;
}

/** Saves a branch's name, address and phone from the version read (CORE-07); its code never changes. */
export async function saveBranch(
  branch: Branch,
  change: { name: string; address: string; phone: string },
): Promise<Branch | null> {
  const { data } = await api.PUT("/api/v1/branches/{id}", {
    params: { path: { id: branch.id ?? "" }, header: { "If-Match": ifMatch(branch.version) } },
    body: change,
  });
  return data ?? null;
}

export async function addRegister(
  branchId: string,
  register: { code: string; name: string },
): Promise<Register | null> {
  const { data } = await api.POST("/api/v1/branches/{id}/registers", {
    params: { path: { id: branchId } },
    body: { code: register.code, ...(register.name ? { name: register.name } : {}) },
  });
  return data ?? null;
}

/** Renames a register, or turns it off or on, from the version read. */
export async function changeRegister(
  register: Register,
  change: { name?: string; active?: boolean },
): Promise<Register | null> {
  const name = change.name ?? register.name ?? "";
  const { data } = await api.PUT("/api/v1/registers/{id}", {
    params: { path: { id: register.id ?? "" }, header: { "If-Match": ifMatch(register.version) } },
    body: { active: change.active ?? register.active ?? true, ...(name ? { name } : {}) },
  });
  return data ?? null;
}

/** A new one-time code for the register, which ends its unused ones; shown once, never kept here. */
export async function makeEnrollmentCode(register: Register): Promise<EnrollmentCode | null> {
  const { data } = await api.POST("/api/v1/registers/{id}/enrollment-codes", {
    params: { path: { id: register.id ?? "" } },
  });
  return data ?? null;
}

/** The next free code like R01, R02 … for a new register in the branch. */
export function nextRegisterCode(registers: readonly Register[]): string {
  const taken = new Set(registers.map((r) => r.code));
  for (let n = 1; n < 100; n++) {
    const code = `R${String(n).padStart(2, "0")}`;
    if (!taken.has(code)) return code;
  }
  return "";
}
