// A-83 Devices (ADMA-08, ../Doc/ui-screens.html; prototype #devices): the enrolled registers with
// what their last heartbeat said, the ones that need help first to hand, and locking a lost or
// stolen one at once. For someone with device.manage; they see their branches' devices only.
import { useTranslation } from "@retailos/i18n";
import {
  Button,
  cx,
  Dialog,
  DialogClose,
  DialogContent,
  DialogFooter,
  DialogTrigger,
  Form,
  FormError,
  FormSubmit,
  FormTextField,
  useToast,
  useZodForm,
} from "@retailos/ui";
import { useQueryClient } from "@tanstack/react-query";
import { Link } from "@tanstack/react-router";
import { ArrowLeft, Monitor, Tablet } from "lucide-react";
import { useState, type ReactNode } from "react";
import { z } from "zod";
import { useBranches, type Branch } from "../onboarding/api";
import { Card, Note } from "../shell/page";
import {
  CLOCK_LIMIT_MS,
  devicesKey,
  matches,
  setLocked,
  useDevice,
  useDevices,
  type Device,
  type Filter,
  type Heartbeat,
} from "./api";

type Tone = "ok" | "warn" | "error" | "neutral";

const FILTERS: Filter[] = ["all", "help", "offline", "old"];

/** "5 minutes ago", in the person's language. */
function useAgo() {
  const { i18n } = useTranslation();
  const format = new Intl.RelativeTimeFormat(i18n.language, { numeric: "auto" });
  return (iso: string | undefined) => {
    if (!iso) return "";
    const seconds = Math.round((new Date(iso).getTime() - Date.now()) / 1000);
    const steps: [Intl.RelativeTimeFormatUnit, number][] = [
      ["day", 86_400],
      ["hour", 3_600],
      ["minute", 60],
    ];
    for (const [unit, size] of steps) {
      if (Math.abs(seconds) >= size) return format.format(Math.round(seconds / size), unit);
    }
    return format.format(0, "minute");
  };
}

const PRINTER = {
  OK: "admin.devices.printer.OK",
  PAPER_LOW: "admin.devices.printer.PAPER_LOW",
  OFFLINE: "admin.devices.printer.OFFLINE",
} as const;

/** The printer's state as the heartbeat reported it; none without a printer. */
function usePrinter() {
  const { t } = useTranslation();
  return (status: string | undefined) =>
    status === undefined
      ? t("admin.devices.printer.NONE")
      : status in PRINTER
        ? t(PRINTER[status as keyof typeof PRINTER])
        : status;
}

export function DevicesPage() {
  const { t } = useTranslation();
  const devices = useDevices();
  const branches = useBranches();
  const [filter, setFilter] = useState<Filter>("all");
  const [chosen, setChosen] = useState<string | undefined>();
  const branchOf = (device: Device) => branches.data?.find((b) => b.id === device.branchId);
  const all = devices.data ?? [];
  const list = all.filter((device) => matches(device, filter));
  const device = list.find((d) => d.id === chosen) ?? list[0];

  return (
    <div className="flex flex-col gap-4">
      <Link
        to="/settings/branches"
        className="flex items-center gap-1.5 self-start text-sm font-semibold text-primary-text hover:underline"
      >
        <ArrowLeft size={16} aria-hidden />
        {t("admin.devices.toBranches")}
      </Link>
      <div className="grid gap-4 lg:grid-cols-[minmax(0,1fr)_minmax(0,420px)] lg:items-start">
        <Card title={t("admin.devices.registers", { count: all.length })}>
          <div role="group" aria-label={t("admin.devices.show")} className="flex flex-wrap gap-2">
            {FILTERS.map((key) => (
              <button
                key={key}
                type="button"
                aria-pressed={filter === key}
                onClick={() => setFilter(key)}
                className={cx(
                  "h-9 rounded-full border px-3.5 text-sm font-medium",
                  filter === key
                    ? "border-primary bg-primary-tint text-primary-text"
                    : "border-border text-fg hover:bg-hover",
                )}
              >
                {key === "help"
                  ? t("admin.devices.filter.help", {
                      count: all.filter((d) => matches(d, "help")).length,
                    })
                  : t(`admin.devices.filter.${key}`)}
              </button>
            ))}
          </div>
          {!devices.data ? (
            <Note>{t(devices.isError ? "form.unexpected" : "admin.signIn.loading")}</Note>
          ) : all.length === 0 ? (
            <Note>{t("admin.devices.none")}</Note>
          ) : list.length === 0 ? (
            <Note>{t("admin.devices.noneHere")}</Note>
          ) : (
            <ul className="flex flex-col gap-2">
              {list.map((d) => (
                <li key={d.id}>
                  <DeviceRow
                    device={d}
                    branch={branchOf(d)}
                    chosen={d.id === device?.id}
                    onChoose={() => setChosen(d.id)}
                  />
                </li>
              ))}
            </ul>
          )}
          <Note>{t("admin.devices.helpMeans")}</Note>
        </Card>
        {device ? (
          <DeviceCard key={device.id} device={device} branch={branchOf(device)} />
        ) : (
          <Card title={t("admin.devices.device")}>
            <Note>{t("admin.devices.choose")}</Note>
          </Card>
        )}
      </div>
    </div>
  );
}

const nameOf = (device: Device, branch: Branch | undefined) =>
  `${branch?.code ?? "?"}-${device.registerCode ?? ""}`;

function StateBadge({ device }: { device: Device }) {
  const { t } = useTranslation();
  const locked = device.status === "LOCKED";
  const help = (device.attention ?? []).length > 0;
  const [tone, key] = locked
    ? (["error", "admin.devices.locked"] as const)
    : help
      ? (["error", "admin.devices.needsHelp"] as const)
      : device.online
        ? (["ok", "admin.devices.online"] as const)
        : (["neutral", "admin.devices.offline"] as const);
  return <Badge tone={tone}>{t(key)}</Badge>;
}

function Badge({ tone, children }: { tone: Tone; children: ReactNode }) {
  return (
    <span
      className={cx(
        "flex-none rounded-full px-2.5 py-1 text-xs font-semibold",
        tone === "ok" && "bg-success-tint text-success-text",
        tone === "warn" && "bg-warning-tint text-warning-text",
        tone === "error" && "bg-error-tint text-error-text",
        tone === "neutral" && "bg-subtle text-fg-muted",
      )}
    >
      {children}
    </span>
  );
}

function PlatformIcon({ device }: { device: Device }) {
  const Icon = device.platform === "ANDROID" ? Tablet : Monitor;
  return (
    <span className="grid size-10 flex-none place-items-center rounded-control bg-subtle text-fg-muted">
      <Icon size={18} aria-hidden />
    </span>
  );
}

function DeviceRow({
  device,
  branch,
  chosen,
  onChoose,
}: {
  device: Device;
  branch: Branch | undefined;
  chosen: boolean;
  onChoose: () => void;
}) {
  const { t } = useTranslation();
  const ago = useAgo();
  const waiting = device.lastHeartbeat?.queueDepth ?? 0;
  return (
    <button
      type="button"
      aria-pressed={chosen}
      onClick={onChoose}
      className={cx(
        "flex w-full items-center gap-3 rounded-control border px-4 py-3 text-left text-sm",
        chosen ? "border-primary bg-primary-tint" : "border-border hover:bg-hover",
      )}
    >
      <PlatformIcon device={device} />
      <span className="flex min-w-0 flex-1 flex-col gap-0.5">
        <b className="font-mono font-semibold text-fg">{nameOf(device, branch)}</b>
        <span className="truncate text-fg-muted">
          {[
            t(`admin.devices.platform.${device.platform === "ANDROID" ? "ANDROID" : "WINDOWS"}`),
            device.appVersion && `v${device.appVersion}`,
            device.online
              ? t("admin.devices.now")
              : device.lastSeenAt && t("admin.devices.seen", { when: ago(device.lastSeenAt) }),
            waiting > 0 && t("admin.devices.waiting", { count: waiting }),
          ]
            .filter(Boolean)
            .join(" · ")}
        </span>
      </span>
      <StateBadge device={device} />
    </button>
  );
}

// ---- One device ----------------------------------------------------------------------------------

function DeviceCard({ device, branch }: { device: Device; branch: Branch | undefined }) {
  const { t, i18n } = useTranslation();
  const ago = useAgo();
  const printer = usePrinter();
  const detail = useDevice(device.id);
  const beat = device.lastHeartbeat;
  const attention = device.attention ?? [];
  const locked = device.status === "LOCKED";
  const date = (iso: string | undefined) =>
    iso
      ? new Date(iso).toLocaleString(i18n.language, {
          day: "numeric",
          month: "short",
          hour: "numeric",
          minute: "2-digit",
        })
      : "—";
  const skew = beat?.clockSkewMs;
  const minutes = skew === undefined ? 0 : Math.round(Math.abs(skew) / 60_000);
  const checks: [string, Tone, string][] = [
    [
      t("admin.devices.check.connection"),
      locked
        ? "error"
        : device.online
          ? "ok"
          : attention.includes("OFFLINE_OVER_A_DAY")
            ? "error"
            : "warn",
      locked
        ? t("admin.devices.locked")
        : device.online
          ? t("admin.devices.online")
          : t("admin.devices.offlineSince", { when: ago(device.lastSeenAt) }),
    ],
    [
      t("admin.devices.check.waiting"),
      !beat?.queueDepth ? "ok" : device.online ? "warn" : "error",
      String(beat?.queueDepth ?? 0),
    ],
    [
      t("admin.devices.check.blocked"),
      beat?.blockedItems ? "error" : "ok",
      beat?.blockedItems
        ? t("admin.devices.blockedItems", { count: beat.blockedItems })
        : String(0),
    ],
    [
      t("admin.devices.check.version"),
      attention.includes("BELOW_MINIMUM_VERSION") ? "error" : "ok",
      attention.includes("BELOW_MINIMUM_VERSION")
        ? t("admin.devices.mustUpdate", { version: device.appVersion ?? "" })
        : (device.appVersion ?? "—"),
    ],
    [
      t("admin.devices.check.clock"),
      skew !== undefined && Math.abs(skew) > CLOCK_LIMIT_MS ? "error" : "ok",
      skew === undefined
        ? "—"
        : Math.abs(skew) > CLOCK_LIMIT_MS
          ? t(skew > 0 ? "admin.devices.fast" : "admin.devices.slow", { count: minutes })
          : t("admin.devices.clockRight"),
    ],
    [
      t("admin.devices.check.printer"),
      beat?.printerStatus === "OK"
        ? "ok"
        : beat?.printerStatus === "PAPER_LOW"
          ? "warn"
          : beat?.printerStatus === "OFFLINE"
            ? "error"
            : "neutral",
      printer(beat?.printerStatus),
    ],
  ];

  return (
    <Card title={nameOf(device, branch)} action={<StateBadge device={device} />}>
      <Note>
        {[
          device.registerName,
          t(`admin.devices.platform.${device.platform === "ANDROID" ? "ANDROID" : "WINDOWS"}`),
          branch?.name,
        ]
          .filter(Boolean)
          .join(" · ")}
      </Note>
      {!beat && <Note>{t("admin.devices.noContact")}</Note>}
      <dl className="flex flex-col divide-y divide-divider text-sm">
        {checks.map(([label, tone, value]) => (
          <div key={label} className="flex items-center justify-between gap-3 py-2">
            <dt className="text-fg">{label}</dt>
            <dd>
              <Badge tone={tone}>{value}</Badge>
            </dd>
          </div>
        ))}
      </dl>
      {attention.includes("OFFLINE_OVER_A_DAY") && !locked && (
        <Banner>
          {t("admin.devices.offlineLong", {
            when: ago(device.lastSeenAt),
            count: beat?.queueDepth ?? 0,
          })}
        </Banner>
      )}
      {attention.includes("CLOCK_OFF") && <Banner>{t("admin.devices.clockOff")}</Banner>}
      {attention.includes("BLOCKED_ITEMS") && <Banner>{t("admin.devices.blockedHelp")}</Banner>}
      <dl className="grid grid-cols-[auto_1fr] gap-x-6 gap-y-2 text-sm">
        <dt className="text-fg-muted">{t("admin.devices.freeDisk")}</dt>
        <dd className="text-fg">
          {beat?.freeDiskMb === undefined
            ? "—"
            : t("admin.devices.gb", { count: Math.round(beat.freeDiskMb / 102.4) / 10 })}
        </dd>
        <dt className="text-fg-muted">{t("admin.devices.lastPush")}</dt>
        <dd className="text-fg">{date(beat?.lastPushAt)}</dd>
        <dt className="text-fg-muted">{t("admin.devices.lastPull")}</dt>
        <dd className="text-fg">{date(beat?.lastPullAt)}</dd>
        <dt className="text-fg-muted">{t("admin.devices.enrolled")}</dt>
        <dd className="text-fg">{date(device.enrolledAt)}</dd>
      </dl>
      <LockButton device={device} name={nameOf(device, branch)} />
      {detail.data?.recentHeartbeats && detail.data.recentHeartbeats.length > 0 && (
        <RecentContacts beats={detail.data.recentHeartbeats.slice(0, 10)} date={date} />
      )}
    </Card>
  );
}

function Banner({ children }: { children: ReactNode }) {
  return (
    <p className="rounded-control bg-warning-tint px-4 py-3 text-sm text-warning-text">
      {children}
    </p>
  );
}

function RecentContacts({
  beats,
  date,
}: {
  beats: Heartbeat[];
  date: (iso: string | undefined) => string;
}) {
  const { t } = useTranslation();
  const printer = usePrinter();
  return (
    <details className="text-sm">
      <summary className="cursor-pointer font-semibold text-fg">
        {t("admin.devices.recent")}
      </summary>
      <table className="mt-2 w-full text-left">
        <thead>
          <tr className="text-xs text-fg-muted">
            <th scope="col" className="py-1 font-medium">
              {t("admin.devices.when")}
            </th>
            <th scope="col" className="py-1 text-right font-medium">
              {t("admin.devices.check.waiting")}
            </th>
            <th scope="col" className="py-1 text-right font-medium">
              {t("admin.devices.check.printer")}
            </th>
          </tr>
        </thead>
        <tbody>
          {beats.map((beat) => (
            <tr key={beat.at} className="border-t border-divider">
              <td className="py-1.5 text-fg">{date(beat.at)}</td>
              <td className="py-1.5 text-right text-fg">{beat.queueDepth ?? 0}</td>
              <td className="py-1.5 text-right text-fg-muted">{printer(beat.printerStatus)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </details>
  );
}

/** Lock or unlock, with a reason the audit log keeps (DEVC-06); locking takes effect at once. */
function LockButton({ device, name }: { device: Device; name: string }) {
  const { t } = useTranslation();
  const toast = useToast();
  const queryClient = useQueryClient();
  const [open, setOpen] = useState(false);
  const locked = device.status === "LOCKED";
  const form = useZodForm(z.object({ reason: z.string().trim().min(1).max(500) }), {
    defaultValues: { reason: "" },
  });

  async function submit({ reason }: { reason: string }) {
    await setLocked(device, !locked, reason);
    await queryClient.invalidateQueries({ queryKey: devicesKey });
    setOpen(false);
    toast({
      title: t(locked ? "admin.devices.unlockedToast" : "admin.devices.lockedToast", { name }),
    });
  }

  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <DialogTrigger asChild>
        <Button
          variant={locked ? "secondary" : "danger-outline"}
          className="self-start"
          onClick={() => {
            form.reset({ reason: "" });
            setOpen(true);
          }}
        >
          {t(locked ? "admin.devices.unlock" : "admin.devices.lock")}
        </Button>
      </DialogTrigger>
      <DialogContent
        title={t(locked ? "admin.devices.unlockAsk" : "admin.devices.lockAsk", { name })}
        description={t(locked ? "admin.devices.unlockLead" : "admin.devices.lockLead")}
      >
        <Form form={form} onSubmit={submit}>
          <FormTextField
            name="reason"
            label={t("admin.devices.reason")}
            hint={t("admin.devices.reasonHint")}
            placeholder={t(locked ? "admin.devices.unlockExample" : "admin.devices.lockExample")}
            maxLength={500}
            autoFocus
          />
          <FormError />
          <DialogFooter>
            <DialogClose asChild>
              <Button variant="secondary">{t("admin.branches.cancel")}</Button>
            </DialogClose>
            {locked ? (
              <FormSubmit>{t("admin.devices.unlock")}</FormSubmit>
            ) : (
              <FormSubmit variant="danger">{t("admin.devices.lock")}</FormSubmit>
            )}
          </DialogFooter>
        </Form>
      </DialogContent>
    </Dialog>
  );
}
