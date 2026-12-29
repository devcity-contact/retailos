// The register's first screens (WEB-08, REGA-02 to REGA-09). In the Windows shell: why the
// encrypted local database can't be opened, if so; device setup (R-01) until the register is
// enrolled; then PIN sign-in (R-02), and who is signed in until the shift screen (R-03) takes over.
// The status screen (R-19) opens from either and goes back to where it was; device settings (R-20)
// open for someone signed in with device.manage here. The register's theme and language apply at
// start, from its settings. A register the server locked shows the lock screen instead, from start
// and within seconds of the shell hearing of it (REGA-07). On Android, which has no bridge yet, the
// encrypted database opens first (REGA-09): its problem screen if it can't, else the start screen.
// Without a shell (a browser, or Android until its bridge), the start screen.
import { Capacitor } from "@capacitor/core";
import { useTranslation } from "@retailos/i18n";
import { Button } from "@retailos/ui";
import { useEffect, useState } from "react";
import { applyDisplay } from "./display";
import { Locked } from "./screens/locked/Locked";
import { DeviceSetup } from "./screens/setup/DeviceSetup";
import { Settings } from "./screens/settings/Settings";
import { PinSignIn } from "./screens/signin/PinSignIn";
import { Status } from "./screens/status/Status";
import { shell, type DatabaseProblem, type Enrollment, type SignedInPerson } from "./shell";

type State =
  | { screen: "loading" }
  | { screen: "start" }
  | { screen: "database"; problem: DatabaseProblem; android?: boolean }
  | { screen: "setup" }
  | { screen: "signin"; device: Enrollment; justEnrolled: boolean }
  | { screen: "signedIn"; device: Enrollment; person: SignedInPerson }
  | { screen: "status"; device: Enrollment; back: State }
  | { screen: "settings"; device: Enrollment; person: SignedInPerson }
  | { screen: "locked"; device: Enrollment; since: string };

/** The database problems whose advice differs on Android (no Windows user, a phone not a PC). */
const ANDROID_TEXT = new Set<DatabaseProblem>(["NOT_PROTECTED", "KEY_UNREADABLE", "FAILED"]);
type AndroidText = "NOT_PROTECTED" | "KEY_UNREADABLE" | "FAILED";

/** How often the screen asks the shell whether the register was locked. */
export const LOCK_CHECK_EVERY_MS = 5_000;

export function App() {
  const { t, i18n } = useTranslation();
  const bridge = shell();
  const android = !bridge && Capacitor.getPlatform() === "android";
  const [state, setState] = useState<State>(
    bridge || android ? { screen: "loading" } : { screen: "start" },
  );

  useEffect(() => {
    if (!android) return;
    let current = true;
    void import("./android/start").then(async ({ startAndroid }) => {
      const database = await startAndroid();
      if (!current) return;
      setState(
        database.ready
          ? { screen: "start" }
          : { screen: "database", problem: database.problem, android: true },
      );
    });
    return () => {
      current = false;
    };
  }, [android]);

  useEffect(() => {
    if (!bridge) return;
    let current = true;
    void (async () => {
      const { database } = await bridge.info();
      if (!database.ready) {
        if (current) setState({ screen: "database", problem: database.problem });
        return;
      }
      await applyDisplay((await bridge.settings()).display, i18n);
      const device = await bridge.device();
      if (!device.enrolled) {
        if (current) setState({ screen: "setup" });
        return;
      }
      const lock = await bridge.lock();
      if (lock.locked) {
        if (current) setState({ screen: "locked", device, since: lock.since });
        return;
      }
      const person = await bridge.person();
      if (current) {
        setState(
          person
            ? { screen: "signedIn", device, person }
            : { screen: "signin", device, justEnrolled: false },
        );
      }
    })();
    return () => {
      current = false;
    };
  }, [bridge]);

  // Once enrolled, the shell may hear at any time that the register was locked.
  const watching =
    state.screen === "signin" ||
    state.screen === "signedIn" ||
    state.screen === "settings" ||
    state.screen === "status";
  const device = "device" in state ? state.device : undefined;
  useEffect(() => {
    if (!bridge || !watching || !device) return;
    const timer = setInterval(() => {
      void bridge.lock().then((lock) => {
        if (lock.locked) setState({ screen: "locked", device, since: lock.since });
      });
    }, LOCK_CHECK_EVERY_MS);
    return () => clearInterval(timer);
  }, [bridge, watching, device]);

  /** A screen heard DEV-002: show the lock screen now, rather than at the next check. */
  const locked = (on: Enrollment) => {
    void bridge?.lock().then((lock) => {
      if (lock.locked) setState({ screen: "locked", device: on, since: lock.since });
    });
  };

  switch (state.screen) {
    case "loading":
      return <main className="min-h-dvh" aria-busy="true" />;
    case "database":
      return (
        <main className="grid min-h-dvh place-items-center p-6">
          <div role="alert" className="flex max-w-md flex-col gap-3 text-center">
            <h1 className="m-0 text-2xl/8 font-semibold">{t("register.database.title")}</h1>
            <p className="m-0 text-base">
              {state.android && ANDROID_TEXT.has(state.problem)
                ? t(`register.database.android.${state.problem as AndroidText}`)
                : t(`register.database.${state.problem}`)}
            </p>
            <p className="m-0 text-[13px] text-fg-muted">
              {t("register.database.code", { code: state.problem })}
            </p>
          </div>
        </main>
      );
    case "setup":
      return bridge ? (
        <DeviceSetup
          shell={bridge}
          onEnrolled={(device) => setState({ screen: "signin", device, justEnrolled: true })}
        />
      ) : null;
    case "signin":
      return bridge ? (
        <PinSignIn
          shell={bridge}
          device={state.device}
          justEnrolled={state.justEnrolled}
          onSignedIn={(person) => setState({ screen: "signedIn", device: state.device, person })}
          onLocked={() => locked(state.device)}
          onStatus={() =>
            setState({
              screen: "status",
              device: state.device,
              back: { ...state, justEnrolled: false },
            })
          }
        />
      ) : null;
    case "status":
      return bridge ? (
        <Status shell={bridge} device={state.device} onBack={() => setState(state.back)} />
      ) : null;
    case "locked":
      return bridge ? (
        <Locked
          shell={bridge}
          device={state.device}
          since={state.since}
          onUnlocked={() =>
            setState({ screen: "signin", device: state.device, justEnrolled: false })
          }
          onStatus={() => setState({ screen: "status", device: state.device, back: state })}
        />
      ) : null;
    case "settings":
      return bridge ? (
        <Settings
          shell={bridge}
          onBack={() => setState({ ...state, screen: "signedIn" })}
          onSaved={(settings) => void applyDisplay(settings.display, i18n)}
        />
      ) : null;
    case "signedIn":
      return (
        <main className="grid min-h-dvh place-items-center p-6">
          <div className="flex max-w-md flex-col items-center gap-4 text-center">
            <h1 className="m-0 text-2xl/8 font-semibold">
              {t("register.signin.signedIn", { name: state.person.fullName })}
            </h1>
            <p className="m-0 text-base text-fg-muted">{t("register.signin.signedInLead")}</p>
            <div className="flex flex-wrap justify-center gap-3">
              <Button
                variant="secondary"
                onClick={() => {
                  void bridge?.signOut();
                  setState({ screen: "signin", device: state.device, justEnrolled: false });
                }}
              >
                {t("register.signin.signOut")}
              </Button>
              <Button
                variant="ghost"
                onClick={() => setState({ screen: "status", device: state.device, back: state })}
              >
                {t("register.status.title")}
              </Button>
              {state.person.permissions.includes("device.manage") && (
                <Button variant="ghost" onClick={() => setState({ ...state, screen: "settings" })}>
                  {t("register.settings.title")}
                </Button>
              )}
            </div>
          </div>
        </main>
      );
    case "start":
      return (
        <main className="grid min-h-dvh place-items-center p-6">
          <div className="flex max-w-sm flex-col items-center gap-4 text-center">
            <span className="grid size-14 place-items-center rounded-card bg-primary text-2xl font-bold text-on-primary">
              R
            </span>
            <h1 className="m-0 text-2xl/8 font-semibold">RetailOS Register</h1>
            <p className="m-0 text-base text-fg-muted">{t("register.start.setUp")}</p>
          </div>
        </main>
      );
  }
}
