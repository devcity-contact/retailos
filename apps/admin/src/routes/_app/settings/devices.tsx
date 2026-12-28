// A-83 Devices (ADMA-08): opened from Branches & registers, for someone who manages devices in
// some branch, as GET /api/v1/devices checks (ADMA-04); they see their branches' devices only.
import { createFileRoute } from "@tanstack/react-router";
import { requirePermission } from "../../../auth/guard";
import { DevicesPage } from "../../../devices/DevicesPage";

export const Route = createFileRoute("/_app/settings/devices")({
  staticData: { titleKey: "admin.devices.title" },
  beforeLoad: ({ context }) => requirePermission(context.auth, { anyOf: ["device.manage"] }),
  component: DevicesPage,
});
