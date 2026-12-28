// What the Devices page reads and changes (ADMA-08, A-83): the enrolled registers' devices with
// their last heartbeat and why one needs help (DEVC-08), one device's recent heartbeats, and
// locking and unlocking (DEVC-06).
import type { ApiComponents } from "@retailos/api-client";
import { useQuery } from "@tanstack/react-query";
import { api } from "../auth/api";

export type Device = ApiComponents["schemas"]["DeviceView"];
export type Heartbeat = ApiComponents["schemas"]["HeartbeatView"];
export type Attention = NonNullable<Device["attention"]>[number];

export const devicesKey = ["devices"] as const;

/** Refreshed every minute: "online" means in touch within the last 5 minutes. */
export function useDevices({ enabled = true }: { enabled?: boolean } = {}) {
  return useQuery({
    queryKey: devicesKey,
    enabled,
    queryFn: async () => (await api.GET("/api/v1/devices")).data ?? [],
    refetchInterval: 60_000,
  });
}

export function useDevice(id: string | undefined) {
  return useQuery({
    queryKey: [...devicesKey, id],
    enabled: Boolean(id),
    queryFn: async () =>
      (await api.GET("/api/v1/devices/{id}", { params: { path: { id: id ?? "" } } })).data ?? null,
    refetchInterval: 60_000,
  });
}

/** Locks or unlocks a device, with the reason the audit log keeps. */
export async function setLocked(device: Device, locked: boolean, reason: string) {
  const options = { params: { path: { id: device.id ?? "" } }, body: { reason } };
  if (locked) await api.POST("/api/v1/devices/{id}/lock", options);
  else await api.POST("/api/v1/devices/{id}/unlock", options);
}

/** The filters of the list (prototype #devices). */
export type Filter = "all" | "help" | "offline" | "old";

export function matches(device: Device, filter: Filter) {
  switch (filter) {
    case "all":
      return true;
    case "help":
      return (device.attention ?? []).length > 0;
    case "offline":
      return !device.online;
    case "old":
      return (device.attention ?? []).includes("BELOW_MINIMUM_VERSION");
  }
}

/** A clock is off when it is more than 5 minutes from the server's (CLOCK_OFF). */
export const CLOCK_LIMIT_MS = 5 * 60_000;
