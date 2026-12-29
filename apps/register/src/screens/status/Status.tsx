// R-19 Status & diagnostics (REGA-05): what the register's heartbeat last learned, for the shop to
// read to support over the phone. Opened from PIN sign-in without signing in: it shows nothing about
// people or money. The sync queue, printer, drawer and scanner, and Sync now, upload logs and full
// resync, come with their tasks. ../Doc/ui-screens.html R-19.
import { useTranslation } from "@retailos/i18n";
import { Button, cx } from "@retailos/ui";
import { useEffect, useState, type ReactNode } from "react";
import type { Enrollment, RegisterStatus, Shell } from "../../shell";

/** How often the screen asks the shell for the latest, while it is open. */
export const REFRESH_EVERY_MS = 5_000;
/** The server's CLOCK_OFF tolerance (DEVC-07). */
const CLOCK_TOLERANCE_MS = 5 * 60_000;
/** Below this, the register may run out of room for sales. */
const LOW_DISK_MB = 1024;

function Card({
  title,
  value,
  attention,
  children,
}: {
  title: string;
  value: string;
  attention: boolean;
  children?: ReactNode;
}) {
  const { t } = useTranslation();
  return (
    <section
      aria-label={title}
      className={cx(
        "flex flex-col gap-2 rounded-card border bg-surface p-5",
        attention ? "border-2 border-warning p-[19px]" : "border-border",
      )}
    >
      <h2 className="m-0 flex items-center justify-between gap-2 text-sm font-semibold text-fg-muted">
        {title}
        {attention && (
          <span className="rounded-full bg-warning-tint px-2 py-0.5 text-xs text-warning-text">
            {t("register.status.attention")}
          </span>
        )}
      </h2>
      <p className="m-0 text-xl font-semibold">{value}</p>
      {children}
    </section>
  );
}

export function Status({
  shell,
  device,
  onBack,
}: {
  shell: Shell;
  device: Enrollment;
  onBack: () => void;
}) {
  const { t, i18n } = useTranslation();
  const [status, setStatus] = useState<RegisterStatus>();
  const [testing, setTesting] = useState(false);

  useEffect(() => {
    let current = true;
    const load = () =>
      void shell.status().then((latest) => {
        if (current) setStatus(latest);
      });
    load();
    const timer = setInterval(load, REFRESH_EVERY_MS);
    return () => {
      current = false;
      clearInterval(timer);
    };
  }, [shell]);

  async function test() {
    setTesting(true);
    try {
      setStatus(await shell.testConnection());
    } finally {
      setTesting(false);
    }
  }

  const time = (iso: string) =>
    new Date(iso).toLocaleTimeString(i18n.language, { hour: "2-digit", minute: "2-digit" });
  const sub = "m-0 text-[13px] text-fg-muted";

  return (
    <main className="flex min-h-dvh flex-col gap-6 p-6">
      <header className="flex flex-wrap items-center gap-4">
        <Button variant="secondary" onClick={onBack}>
          {t("register.status.back")}
        </Button>
        <h1 className="m-0 text-2xl/8 font-semibold">{t("register.status.title")}</h1>
        <p className="m-0 text-sm text-fg-muted">{t("register.status.lead")}</p>
      </header>
      {!status ? (
        <p className="m-0 text-fg-muted" aria-busy="true">
          {t("register.status.loading")}
        </p>
      ) : (
        <div className="grid grid-cols-[repeat(auto-fill,minmax(260px,1fr))] gap-4">
          <Card
            title={t("register.status.connection")}
            value={
              status.connection.state === "ONLINE"
                ? t("register.status.ONLINE", { ms: status.connection.latencyMs ?? 0 })
                : t(`register.status.${status.connection.state}`)
            }
            attention={
              status.connection.state !== "ONLINE" && status.connection.state !== "CHECKING"
            }
          >
            <p className={sub}>
              {status.connection.checkedAt
                ? t("register.status.checkedAt", { time: time(status.connection.checkedAt) })
                : t("register.status.notChecked")}
              {status.connection.state !== "ONLINE" &&
                status.connection.checkedAt &&
                " · " +
                  (status.connection.lastOnlineAt
                    ? t("register.status.lastOnline", {
                        time: time(status.connection.lastOnlineAt),
                      })
                    : t("register.status.neverOnline"))}
            </p>
            <Button
              variant="secondary"
              className="self-start"
              disabled={testing}
              onClick={() => void test()}
            >
              {testing ? t("register.status.testing") : t("register.status.test")}
            </Button>
          </Card>
          <ClockCard skewMs={status.clockSkewMs} sub={sub} />
          <Card
            title={t("register.status.storage")}
            value={
              status.storage.freeMb === null
                ? t("register.status.unknown")
                : status.storage.freeMb < LOW_DISK_MB
                  ? t("register.status.freeMb", { mb: status.storage.freeMb })
                  : t("register.status.freeGb", {
                      gb: (status.storage.freeMb / 1024).toFixed(1),
                    })
            }
            attention={status.storage.freeMb !== null && status.storage.freeMb < LOW_DISK_MB}
          >
            <p className={sub}>
              {status.storage.freeMb !== null && status.storage.freeMb < LOW_DISK_MB
                ? t("register.status.lowDisk")
                : status.storage.databaseMb === null
                  ? t("register.status.unknown")
                  : t("register.status.database", { mb: status.storage.databaseMb })}
            </p>
          </Card>
          <Card
            title={t("register.status.app")}
            value={t("register.status.version", { version: status.app.version })}
            attention={status.app.belowMinimum}
          >
            <p className={sub}>
              {status.app.belowMinimum
                ? t("register.status.update", { minimum: status.app.minimumVersion })
                : status.app.minimumVersion === null && status.connection.state !== "ONLINE"
                  ? t("register.status.versionUnknown")
                  : t("register.status.upToDate")}
            </p>
            <p className={sub}>
              {t("register.signin.register", {
                branch: device.branchCode,
                register: device.registerCode,
              })}
            </p>
            <p className={cx(sub, "font-mono break-all")}>
              {t("register.status.device", { id: device.deviceId })}
            </p>
          </Card>
        </div>
      )}
    </main>
  );
}

function ClockCard({ skewMs, sub }: { skewMs: number | null; sub: string }) {
  const { t } = useTranslation();
  if (skewMs === null) {
    return (
      <Card
        title={t("register.status.clock")}
        value={t("register.status.unknown")}
        attention={false}
      >
        <p className={sub}>{t("register.status.clockUnknown")}</p>
      </Card>
    );
  }
  const seconds = Math.round(Math.abs(skewMs) / 1000);
  const off = Math.abs(skewMs) > CLOCK_TOLERANCE_MS;
  return (
    <Card
      title={t("register.status.clock")}
      value={
        off
          ? t(skewMs > 0 ? "register.status.clockAhead" : "register.status.clockBehind", {
              seconds,
            })
          : t("register.status.clockInSync")
      }
      attention={off}
    >
      <p className={sub}>
        {off ? t("register.status.clockFix") : t("register.status.clockDiff", { seconds })}
      </p>
    </Card>
  );
}
