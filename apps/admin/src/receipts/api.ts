// What the Receipts page reads and changes (ADMA-09, A-84): the shop's receipt template (BIZ-03),
// which every register prints from once it syncs.
import type { ApiComponents } from "@retailos/api-client";
import { useQuery } from "@tanstack/react-query";
import { api } from "../auth/api";
import { ifMatch } from "../onboarding/api";

export type ReceiptSettings = ApiComponents["schemas"]["ReceiptSettingsView"];
export type SettingsChange = ApiComponents["schemas"]["SettingsChange"];

export const settingsKey = ["tenant", "settings"] as const;

/** A text line of 80 mm paper, as the server takes it; 58 mm paper fits 32. */
export const LINE = 42;
export const NARROW_LINE = 32;

export const LANGUAGES = ["EN", "EN_SI", "EN_TA", "ALL"] as const;
export const PAPER = ["80", "58"] as const;
export const INVOICE_PAPER = ["A4", "80"] as const;

export function useReceiptSettings() {
  return useQuery({
    queryKey: settingsKey,
    queryFn: async () => (await api.GET("/api/v1/tenant/settings")).data ?? null,
  });
}

/** Saves every setting from the version read (CORE-07): "0" before the first save. */
export async function saveReceiptSettings(
  settings: ReceiptSettings,
  change: SettingsChange,
): Promise<ReceiptSettings | null> {
  const { data } = await api.PUT("/api/v1/tenant/settings", {
    params: { header: { "If-Match": ifMatch(settings.version) } },
    body: change,
  });
  return data ?? null;
}
