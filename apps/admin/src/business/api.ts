// What the Business profile page reads and changes (ADMA-05, A-80): the profile and the industry
// modules (BIZ-02, BIZ-05), the logo (BIZ-03) and the plan with its usage (BIZ-06).
import type { ApiComponents } from "@retailos/api-client";
import { useQuery } from "@tanstack/react-query";
import { useEffect, useState } from "react";
import { api } from "../auth/api";

export type Plan = ApiComponents["schemas"]["PlanView"];

export const planKey = ["tenant", "plan"] as const;

export function usePlan() {
  return useQuery({
    queryKey: planKey,
    queryFn: async () => (await api.GET("/api/v1/tenant/plan")).data ?? null,
  });
}

/** The industry modules a shop can turn on (BIZ-05). */
export const MODULES = ["PHARMACY", "GROCERY"] as const;
export type Module = (typeof MODULES)[number];

export async function switchModule(module: Module, enabled: boolean) {
  await api.PUT("/api/v1/tenant/modules/{key}", {
    params: { path: { key: module } },
    body: { enabled },
  });
}

/** PNG or JPEG up to 500 KB, as the server takes it (BIZ-03, LogoService). */
export const LOGO_TYPES = ["image/png", "image/jpeg"];
export const LOGO_MAX_BYTES = 500 * 1024;

export async function uploadLogo(file: File) {
  const body = new FormData();
  body.append("file", file);
  // A FormData body goes as multipart/form-data, with the browser's own boundary.
  const { data } = await api.POST("/api/v1/tenant/logo", { body: body as never });
  return data ?? null;
}

/**
 * The logo as a URL an <img> can show. The image needs the access token, which an <img> can't
 * send, so it is fetched like any call and shown from memory; `logoUrl` changes with each upload.
 */
export function useLogo(logoUrl: string | undefined): string | null {
  const image = useQuery({
    queryKey: ["tenant", "logo", logoUrl],
    enabled: Boolean(logoUrl),
    queryFn: async () => {
      const { data } = await api.GET("/api/v1/tenant/logo", { parseAs: "blob" });
      return (data as Blob | undefined) ?? null;
    },
  });
  const [url, setUrl] = useState<string | null>(null);
  useEffect(() => {
    if (!image.data) {
      setUrl(null);
      return;
    }
    const objectUrl = URL.createObjectURL(image.data);
    setUrl(objectUrl);
    return () => URL.revokeObjectURL(objectUrl);
  }, [image.data]);
  return logoUrl ? url : null;
}
