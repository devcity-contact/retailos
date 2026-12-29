// The register's first screens (WEB-08, REGA-02, REGA-03). In the Windows shell: why the encrypted
// local database can't be opened, if so; device setup (R-01) until the register is enrolled; then
// which register it is, until PIN sign-in (R-02, REGA-04) takes over. Without a shell (a browser, or
// Android until its bridge), the start screen.
import { useTranslation } from "@retailos/i18n";
import { useEffect, useState } from "react";
import { DeviceSetup } from "./screens/setup/DeviceSetup";
import { shell, type DatabaseProblem, type Enrollment } from "./shell";

type State =
  | { screen: "loading" }
  | { screen: "start" }
  | { screen: "database"; problem: DatabaseProblem }
  | { screen: "setup" }
  | { screen: "enrolled"; device: Enrollment };

export function App() {
  const { t } = useTranslation();
  const bridge = shell();
  const [state, setState] = useState<State>(bridge ? { screen: "loading" } : { screen: "start" });

  useEffect(() => {
    if (!bridge) return;
    let current = true;
    void (async () => {
      const { database } = await bridge.info();
      if (!database.ready) {
        if (current) setState({ screen: "database", problem: database.problem });
        return;
      }
      const device = await bridge.device();
      if (current) setState(device.enrolled ? { screen: "enrolled", device } : { screen: "setup" });
    })();
    return () => {
      current = false;
    };
  }, [bridge]);

  switch (state.screen) {
    case "loading":
      return <main className="min-h-dvh" aria-busy="true" />;
    case "database":
      return (
        <main className="grid min-h-dvh place-items-center p-6">
          <div role="alert" className="flex max-w-md flex-col gap-3 text-center">
            <h1 className="m-0 text-2xl/8 font-semibold">{t("register.database.title")}</h1>
            <p className="m-0 text-base">{t(`register.database.${state.problem}`)}</p>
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
          onEnrolled={(device) => setState({ screen: "enrolled", device })}
        />
      ) : null;
    case "enrolled":
      return (
        <main className="grid min-h-dvh place-items-center p-6">
          <div role="status" className="flex max-w-md flex-col items-center gap-3 text-center">
            <h1 className="m-0 text-2xl/8 font-semibold">
              {t("register.setup.doneTitle", {
                register: `${state.device.branchCode}-${state.device.registerCode}`,
              })}
            </h1>
            <p className="m-0 text-base text-fg-muted">
              {t("register.setup.doneLead", { branch: state.device.branchCode })}
            </p>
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
