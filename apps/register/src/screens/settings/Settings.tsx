// R-20 Device settings (REGA-06): this register's printer, scanner, theme and language, for an owner
// or manager (device.manage here). The shell checks that again and every value, and audits the save.
// Printing and the drawer (REGX-10), scans in a sale (REGC-04), the receipt preview, touch and
// training mode come with their tasks. ../Doc/user-guide.html#register-settings.
import { useTranslation } from "@retailos/i18n";
import { Button, cx } from "@retailos/ui";
import { useEffect, useId, useState, type ReactNode } from "react";
import type { DeviceSettings, Shell, SettingsProblem } from "../../shell";

type Tab = "printer" | "scanner" | "display";
const TABS: Tab[] = ["printer", "scanner", "display"];

function Row({
  label,
  help,
  htmlFor,
  children,
}: {
  label: string;
  help?: string;
  htmlFor?: string;
  children: ReactNode;
}) {
  return (
    <div className="flex flex-wrap items-center justify-between gap-3 border-b border-border py-4 last:border-b-0">
      <div className="flex min-w-[220px] flex-1 flex-col gap-0.5">
        {htmlFor ? (
          <label htmlFor={htmlFor} className="font-semibold">
            {label}
          </label>
        ) : (
          <span className="font-semibold">{label}</span>
        )}
        {help && <span className="text-[13px] text-fg-muted">{help}</span>}
      </div>
      <div className="flex flex-wrap items-center gap-2">{children}</div>
    </div>
  );
}

/** One of a few choices, as pressed buttons in a labelled group. */
function Choice<T extends string | number>({
  label,
  value,
  options,
  onChange,
}: {
  label: string;
  value: T;
  options: [T, string][];
  onChange: (value: T) => void;
}) {
  return (
    <div role="group" aria-label={label} className="flex gap-1 rounded-control bg-hover p-1">
      {options.map(([option, text]) => (
        <button
          key={option}
          type="button"
          aria-pressed={value === option}
          onClick={() => onChange(option)}
          className={cx(
            "min-h-10 rounded-control px-4 text-sm font-semibold",
            value === option ? "bg-surface shadow-sm" : "text-fg-muted",
          )}
        >
          {text}
        </button>
      ))}
    </div>
  );
}

function Toggle({
  label,
  checked,
  onChange,
}: {
  label: string;
  checked: boolean;
  onChange: (checked: boolean) => void;
}) {
  return (
    <input
      type="checkbox"
      role="switch"
      aria-label={label}
      checked={checked}
      onChange={(event) => onChange(event.target.checked)}
      className="size-6 accent-primary"
    />
  );
}

const field =
  "h-11 rounded-control border border-border bg-surface px-3 outline-none focus:border-2 focus:border-primary";

export function Settings({
  shell,
  onBack,
  onSaved,
}: {
  shell: Shell;
  onBack: () => void;
  onSaved: (settings: DeviceSettings) => void;
}) {
  const { t } = useTranslation();
  const id = useId();
  const [saved, setSaved] = useState<DeviceSettings>();
  const [draft, setDraft] = useState<DeviceSettings>();
  const [tab, setTab] = useState<Tab>("printer");
  const [problem, setProblem] = useState<SettingsProblem | "FAILED" | "ADDRESS">();
  const [done, setDone] = useState(false);
  const [busy, setBusy] = useState(false);
  const [scan, setScan] = useState({ text: "", last: "" });

  useEffect(() => {
    void shell.settings().then((settings) => {
      setSaved(settings);
      setDraft(settings);
    });
  }, [shell]);

  if (!saved || !draft) {
    return <main className="min-h-dvh" aria-busy="true" />;
  }
  const dirty = JSON.stringify(saved) !== JSON.stringify(draft);

  function change<S extends keyof DeviceSettings>(section: S, values: Partial<DeviceSettings[S]>) {
    setDone(false);
    setProblem(undefined);
    setDraft((current) => current && { ...current, [section]: { ...current[section], ...values } });
  }

  async function save() {
    if (!draft || busy) return;
    const printer = draft.printer;
    const address = printer.connection === "network" ? printer.address?.trim() || null : null;
    if (printer.connection === "network" && !address) {
      setTab("printer");
      setProblem("ADDRESS");
      return;
    }
    setBusy(true);
    try {
      const result = await shell.saveSettings({ ...draft, printer: { ...printer, address } });
      if (result.ok) {
        setSaved(result.settings);
        setDraft(result.settings);
        setDone(true);
        onSaved(result.settings);
      } else {
        setProblem(result.problem);
      }
    } catch {
      setProblem("FAILED");
    } finally {
      setBusy(false);
    }
  }

  const { printer, scanner, display } = draft;
  return (
    <main className="flex min-h-dvh flex-col">
      <header className="flex flex-wrap items-center gap-4 p-6 pb-0">
        <Button variant="secondary" onClick={onBack}>
          {t("register.settings.back")}
        </Button>
        <h1 className="m-0 text-2xl/8 font-semibold">{t("register.settings.title")}</h1>
      </header>
      <div className="grid flex-1 content-start gap-6 p-6 md:grid-cols-[220px_1fr]">
        <nav aria-label={t("register.settings.sections")} className="flex flex-col gap-1">
          {TABS.map((key) => (
            <button
              key={key}
              type="button"
              aria-current={tab === key ? "page" : undefined}
              onClick={() => setTab(key)}
              className={cx(
                "min-h-11 rounded-control px-4 text-left font-semibold",
                tab === key ? "bg-primary-tint text-primary-text" : "hover:bg-hover",
              )}
            >
              {t(`register.settings.tab.${key}`)}
            </button>
          ))}
        </nav>
        <section
          aria-labelledby={`${id}-${tab}`}
          className="rounded-card border border-border bg-surface px-5 py-2"
        >
          <h2 id={`${id}-${tab}`} className="m-0 pt-3 text-lg font-semibold">
            {t(`register.settings.tab.${tab}`)}
          </h2>
          {tab === "printer" && (
            <>
              <Row
                label={t("register.settings.connection")}
                help={t("register.settings.connectionHelp")}
              >
                <Choice
                  label={t("register.settings.connection")}
                  value={printer.connection}
                  options={[
                    ["usb", "USB"],
                    ["network", t("register.settings.network")],
                  ]}
                  onChange={(connection) => change("printer", { connection })}
                />
              </Row>
              {printer.connection === "network" && (
                <Row
                  label={t("register.settings.address")}
                  help={t("register.settings.addressHelp")}
                  htmlFor={`${id}-address`}
                >
                  <input
                    id={`${id}-address`}
                    value={printer.address ?? ""}
                    maxLength={253}
                    autoComplete="off"
                    placeholder="192.168.1.50"
                    aria-invalid={problem === "ADDRESS" ? true : undefined}
                    onChange={(event) => change("printer", { address: event.target.value })}
                    className={cx(field, "w-44")}
                  />
                  <input
                    aria-label={t("register.settings.port")}
                    inputMode="numeric"
                    value={String(printer.port)}
                    maxLength={5}
                    onChange={(event) => {
                      const port = Number(event.target.value.replace(/\D/g, "") || "0");
                      change("printer", { port });
                    }}
                    className={cx(field, "w-24")}
                  />
                </Row>
              )}
              <Row
                label={t("register.settings.paperWidth")}
                help={t("register.settings.paperWidthHelp")}
              >
                <Choice
                  label={t("register.settings.paperWidth")}
                  value={printer.paperWidth}
                  options={[
                    [80, "80 mm"],
                    [58, "58 mm"],
                  ]}
                  onChange={(paperWidth) => change("printer", { paperWidth })}
                />
              </Row>
              <Row label={t("register.settings.raster")} help={t("register.settings.rasterHelp")}>
                <Toggle
                  label={t("register.settings.raster")}
                  checked={printer.rasterScripts}
                  onChange={(rasterScripts) => change("printer", { rasterScripts })}
                />
              </Row>
              <Row label={t("register.settings.drawer")} help={t("register.settings.drawerHelp")}>
                <Toggle
                  label={t("register.settings.drawer")}
                  checked={printer.drawerOnCash}
                  onChange={(drawerOnCash) => change("printer", { drawerOnCash })}
                />
              </Row>
              <Row label={t("register.settings.copies")} help={t("register.settings.copiesHelp")}>
                <Choice
                  label={t("register.settings.copies")}
                  value={printer.copies}
                  options={[
                    [1, "1"],
                    [2, "2"],
                  ]}
                  onChange={(copies) => change("printer", { copies })}
                />
              </Row>
            </>
          )}
          {tab === "scanner" && (
            <>
              <Row label={t("register.settings.suffix")} help={t("register.settings.suffixHelp")}>
                <Choice
                  label={t("register.settings.suffix")}
                  value={scanner.suffix}
                  options={[
                    ["enter", "Enter"],
                    ["tab", "Tab"],
                    ["none", t("register.settings.none")],
                  ]}
                  onChange={(suffix) => change("scanner", { suffix })}
                />
              </Row>
              <Row
                label={t("register.settings.prefix")}
                help={t("register.settings.prefixHelp")}
                htmlFor={`${id}-prefix`}
              >
                <input
                  id={`${id}-prefix`}
                  value={scanner.prefix}
                  maxLength={4}
                  autoComplete="off"
                  onChange={(event) => change("scanner", { prefix: event.target.value })}
                  className={cx(field, "w-24")}
                />
              </Row>
              <Row label={t("register.settings.beep")} help={t("register.settings.beepHelp")}>
                <Toggle
                  label={t("register.settings.beep")}
                  checked={scanner.beep}
                  onChange={(beep) => change("scanner", { beep })}
                />
              </Row>
              <Row
                label={t("register.settings.scanTest")}
                help={t("register.settings.scanTestHelp")}
                htmlFor={`${id}-scan`}
              >
                <div className="flex flex-col gap-1">
                  <input
                    id={`${id}-scan`}
                    value={scan.text}
                    autoComplete="off"
                    maxLength={200}
                    onChange={(event) => setScan({ ...scan, text: event.target.value })}
                    onKeyDown={(event) => {
                      if (event.key !== "Enter" && event.key !== "Tab") return;
                      event.preventDefault();
                      setScan({
                        text: "",
                        last: t("register.settings.scanned", {
                          code: scan.text,
                          key: event.key,
                        }),
                      });
                    }}
                    className={cx(field, "w-64")}
                  />
                  <span role="status" className="text-[13px] text-fg-muted">
                    {scan.last || t("register.settings.waiting")}
                  </span>
                </div>
              </Row>
            </>
          )}
          {tab === "display" && (
            <>
              <Row label={t("register.settings.theme")} help={t("register.settings.themeHelp")}>
                <Choice
                  label={t("register.settings.theme")}
                  value={display.theme}
                  options={[
                    ["light", t("register.settings.light")],
                    ["dark", t("register.settings.dark")],
                    ["system", t("register.settings.auto")],
                  ]}
                  onChange={(theme) => change("display", { theme })}
                />
              </Row>
              <Row
                label={t("register.settings.language")}
                help={t("register.settings.languageHelp")}
              >
                <Choice
                  label={t("register.settings.language")}
                  value={display.language}
                  options={[
                    ["en", "English"],
                    ["si", "සිංහල"],
                    ["ta", "தமிழ்"],
                  ]}
                  onChange={(language) => change("display", { language })}
                />
              </Row>
            </>
          )}
        </section>
      </div>
      <footer className="sticky bottom-0 flex flex-wrap items-center justify-end gap-3 border-t border-border bg-surface px-6 py-4">
        <p
          role={problem ? "alert" : "status"}
          className={cx(
            "m-0 mr-auto text-sm",
            problem ? "font-semibold text-error-text" : "text-fg-muted",
          )}
        >
          {problem
            ? t(`register.settings.${problem}`)
            : dirty
              ? t("register.settings.unsaved")
              : done
                ? t("register.settings.saved")
                : ""}
        </p>
        <Button
          variant="secondary"
          disabled={!dirty || busy}
          onClick={() => {
            setDraft(saved);
            setProblem(undefined);
          }}
        >
          {t("register.settings.discard")}
        </Button>
        <Button variant="primary" disabled={!dirty || busy} onClick={() => void save()}>
          {busy ? t("register.settings.saving") : t("register.settings.save")}
        </Button>
      </footer>
    </main>
  );
}
