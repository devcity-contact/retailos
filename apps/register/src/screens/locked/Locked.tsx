// The lock screen (REGA-07): the owner locked this register in the back office, or it was replaced
// or turned off, so the server refuses it (DEV-002). Nothing can be done on it here but ask again
// and read its status for support; it opens only when the server lets it in again, on Check again or
// by itself within a minute (the shell's heartbeat), since it asks the shell every few seconds.
// ../Doc/user-guide.html#register-locked.
import { useTranslation } from "@retailos/i18n";
import { Button } from "@retailos/ui";
import { useEffect, useState } from "react";
import type { Enrollment, Shell } from "../../shell";

export function Locked({
  shell,
  device,
  since,
  onUnlocked,
  onStatus,
}: {
  shell: Shell;
  device: Enrollment;
  since: string;
  onUnlocked: () => void;
  onStatus: () => void;
}) {
  const { t, i18n } = useTranslation();
  const [checking, setChecking] = useState(false);
  const [stillLocked, setStillLocked] = useState(false);

  useEffect(() => {
    const timer = setInterval(() => {
      void shell.lock().then((lock) => {
        if (!lock.locked) onUnlocked();
      });
    }, 5_000);
    return () => clearInterval(timer);
  }, [shell, onUnlocked]);

  async function check() {
    setChecking(true);
    setStillLocked(false);
    try {
      const lock = await shell.checkLock();
      if (!lock.locked) {
        onUnlocked();
        return;
      }
      setStillLocked(true);
    } finally {
      setChecking(false);
    }
  }

  const when = new Date(since).toLocaleString(i18n.language, {
    day: "numeric",
    month: "short",
    hour: "2-digit",
    minute: "2-digit",
  });
  return (
    <main className="grid min-h-dvh place-items-center p-6">
      <div className="flex max-w-md flex-col items-center gap-4 text-center">
        <span
          aria-hidden="true"
          className="grid size-14 place-items-center rounded-card bg-error-tint text-2xl text-error-text"
        >
          🔒
        </span>
        <h1 className="m-0 text-2xl/8 font-semibold">{t("register.locked.title")}</h1>
        <p className="m-0 text-base">{t("register.locked.lead")}</p>
        <p className="m-0 text-[13px] text-fg-muted">
          {t("register.locked.since", {
            branch: device.branchCode,
            register: device.registerCode,
            time: when,
          })}
        </p>
        {stillLocked && (
          <p role="alert" className="m-0 text-sm font-semibold text-error-text">
            {t("register.locked.stillLocked")}
          </p>
        )}
        <div className="flex flex-wrap justify-center gap-3">
          <Button variant="primary" disabled={checking} onClick={() => void check()}>
            {checking ? t("register.locked.checking") : t("register.locked.check")}
          </Button>
          <Button variant="ghost" onClick={onStatus}>
            {t("register.status.title")}
          </Button>
        </div>
      </div>
    </main>
  );
}
