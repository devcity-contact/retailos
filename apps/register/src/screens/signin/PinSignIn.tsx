// R-02 PIN sign-in, online (REGA-04): staff pick their name and type their PIN. The shell checks it
// with the server as this register; the person's token never reaches this page. Offline sign-in
// (synced PIN hashes, PULL-06) and the shift that follows (R-03) come with their tasks.
import { useTranslation } from "@retailos/i18n";
import { Button, cx } from "@retailos/ui";
import { useEffect, useId, useRef, useState, type FormEvent } from "react";
import type {
  Enrollment,
  ServerProblem,
  Shell,
  SignInProblem,
  SignedInPerson,
  StaffMember,
} from "../../shell";

const KEYS = ["1", "2", "3", "4", "5", "6", "7", "8", "9"];

type Staff =
  | { state: "loading" }
  | { state: "ready"; people: StaffMember[] }
  | { state: "failed"; problem: ServerProblem };

export function PinSignIn({
  shell,
  device,
  justEnrolled = false,
  onSignedIn,
  onStatus,
  onLocked,
}: {
  shell: Shell;
  device: Enrollment;
  justEnrolled?: boolean;
  onSignedIn: (person: SignedInPerson) => void;
  /** Opens the register's status screen (R-19); nobody needs to sign in for it. */
  onStatus?: () => void;
  /** The server refused this register (DEV-002): the app shows the lock screen (REGA-07). */
  onLocked?: () => void;
}) {
  const { t } = useTranslation();
  const [staff, setStaff] = useState<Staff>({ state: "loading" });
  const [picked, setPicked] = useState<StaffMember>();
  const [pin, setPin] = useState("");
  const [problem, setProblem] = useState<{ code: SignInProblem; minutes?: number }>();
  const [busy, setBusy] = useState(false);
  const pinInput = useRef<HTMLInputElement>(null);
  const pinId = useId();
  const register = `${device.branchCode}-${device.registerCode}`;

  async function load() {
    setStaff({ state: "loading" });
    const result = await shell.staff();
    if (!result.ok && result.problem === "DEVICE_LOCKED") onLocked?.();
    setStaff(
      result.ok
        ? { state: "ready", people: result.people }
        : { state: "failed", problem: result.problem },
    );
  }

  // Once on opening; "Try again" loads again.
  useEffect(() => {
    void load();
  }, []);

  function pick(person: StaffMember) {
    setPicked(person);
    setPin("");
    setProblem(undefined);
    pinInput.current?.focus();
  }

  function press(key: string) {
    setProblem(undefined);
    setPin((current) => (current.length < 6 ? current + key : current));
    pinInput.current?.focus();
  }

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (busy) return;
    if (!picked) {
      setProblem({ code: "PIN_FORMAT" });
      return;
    }
    if (!/^\d{4,6}$/.test(pin)) {
      setProblem({ code: "PIN_FORMAT" });
      return;
    }
    setBusy(true);
    try {
      const result = await shell.signIn(picked.userId, pin);
      if (result.ok) {
        onSignedIn(result.person);
        return;
      }
      if (result.problem === "DEVICE_LOCKED") onLocked?.();
      setPin("");
      setProblem({
        code: result.problem,
        ...(result.retryAfterSeconds
          ? { minutes: Math.max(1, Math.ceil(result.retryAfterSeconds / 60)) }
          : {}),
      });
    } catch {
      setProblem({ code: "FAILED" });
    } finally {
      setBusy(false);
      pinInput.current?.focus();
    }
  }

  const message = problem
    ? !picked && problem.code === "PIN_FORMAT"
      ? t("register.signin.pickFirst")
      : problem.code === "LOCKED_OUT"
        ? t("register.signin.LOCKED_OUT", { count: problem.minutes ?? 5 })
        : t(`register.signin.${problem.code}`)
    : undefined;

  return (
    <main className="grid min-h-dvh grid-rows-[auto_1fr] gap-6 p-6">
      <header className="flex flex-wrap items-baseline justify-between gap-2">
        <p className="m-0 text-sm font-semibold text-fg-muted">
          {t("register.signin.register", {
            branch: device.branchCode,
            register: device.registerCode,
          })}
        </p>
        {justEnrolled && (
          <p role="status" className="m-0 text-sm text-fg-muted">
            {t("register.signin.ready", { register })}
          </p>
        )}
        {onStatus && (
          <Button variant="ghost" onClick={onStatus}>
            {t("register.status.title")}
          </Button>
        )}
      </header>
      <div className="grid content-start gap-6 lg:grid-cols-[1fr_360px]">
        <section aria-labelledby={`${pinId}-who`} className="flex flex-col gap-4">
          <h1 id={`${pinId}-who`} className="m-0 text-2xl/8 font-semibold">
            {t("register.signin.title")}
          </h1>
          {staff.state === "loading" && (
            <p className="m-0 text-fg-muted" aria-busy="true">
              {t("register.signin.loading")}
            </p>
          )}
          {staff.state === "failed" && (
            <div role="alert" className="flex flex-col items-start gap-3">
              <p className="m-0 font-semibold text-error-text">
                {t(`register.signin.${staff.problem}`)}
              </p>
              <Button variant="secondary" onClick={() => void load()}>
                {t("register.signin.retry")}
              </Button>
            </div>
          )}
          {staff.state === "ready" && staff.people.length === 0 && (
            <p className="m-0 text-fg-muted">{t("register.signin.noStaff")}</p>
          )}
          {staff.state === "ready" && staff.people.length > 0 && (
            <ul
              aria-label={t("register.signin.staff")}
              className="m-0 grid list-none grid-cols-[repeat(auto-fill,minmax(160px,1fr))] gap-3 p-0"
            >
              {staff.people.map((person) => (
                <li key={person.userId}>
                  <button
                    type="button"
                    aria-pressed={picked?.userId === person.userId}
                    onClick={() => pick(person)}
                    className={cx(
                      "flex w-full flex-col items-start gap-1 rounded-card border bg-surface p-4 text-left",
                      picked?.userId === person.userId
                        ? "border-2 border-primary p-[15px]"
                        : "border-border hover:bg-hover",
                    )}
                  >
                    <span className="font-semibold">{person.fullName}</span>
                    <span className="text-[13px] text-fg-muted">{person.roles.join(", ")}</span>
                  </button>
                </li>
              ))}
            </ul>
          )}
        </section>
        <form
          onSubmit={submit}
          noValidate
          className="flex flex-col gap-4 rounded-card border border-border bg-surface p-5"
        >
          <label htmlFor={pinId} className="text-base font-semibold">
            {picked
              ? t("register.signin.pinFor", { name: picked.fullName })
              : t("register.signin.pin")}
          </label>
          <input
            id={pinId}
            ref={pinInput}
            type="password"
            inputMode="numeric"
            autoComplete="off"
            maxLength={6}
            value={pin}
            aria-invalid={problem ? true : undefined}
            aria-describedby={message ? `${pinId}-problem` : undefined}
            onChange={(event) => {
              setProblem(undefined);
              setPin(event.target.value.replace(/\D/g, "").slice(0, 6));
            }}
            className="h-14 rounded-control border border-border bg-surface px-3 text-center text-2xl tracking-[0.5em] outline-none focus:border-2 focus:border-primary"
          />
          {message && (
            <p
              id={`${pinId}-problem`}
              role="alert"
              className="m-0 text-sm font-semibold text-error-text"
            >
              {message}
            </p>
          )}
          <div className="grid grid-cols-3 gap-2">
            {KEYS.map((key) => (
              <Button key={key} type="button" variant="secondary" onClick={() => press(key)}>
                {key}
              </Button>
            ))}
            <Button type="button" variant="ghost" onClick={() => setPin("")}>
              {t("register.signin.clear")}
            </Button>
            <Button type="button" variant="secondary" onClick={() => press("0")}>
              0
            </Button>
            <Button
              type="button"
              variant="ghost"
              aria-label={t("register.signin.backspace")}
              onClick={() => setPin((current) => current.slice(0, -1))}
            >
              ⌫
            </Button>
          </div>
          <Button type="submit" variant="primary" disabled={busy}>
            {busy ? t("register.signin.signingIn") : t("register.signin.signIn")}
          </Button>
        </form>
      </div>
    </main>
  );
}
