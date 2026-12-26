// A-05 Onboarding wizard (ADMA-03, ../Doc/ui-screens.html; prototype #onboard): a new shop's first
// set-up, one step at a time, full screen. It opens at the next pending step, so the owner can
// stop ("Finish later") and come back; sign-in opens it until every step is done or skipped.
import { ApiError } from "@retailos/api-client";
import { useTranslation, type TranslationKey } from "@retailos/i18n";
import { Button, cx } from "@retailos/ui";
import { Link, useNavigate } from "@tanstack/react-router";
import { Check, Circle, CircleDashed, Clock, Store } from "lucide-react";
import { useState, type ComponentType, type ReactNode } from "react";
import { useSession } from "../session";
import { LanguageSwitch } from "../shell/AppShell";
import { STEPS, useProgress, useRecordStep, type Progress, type Step } from "./api";
import {
  BranchStep,
  BusinessStep,
  ProductsStep,
  RegisterStep,
  StaffStep,
  TaxStep,
  type StepProps,
} from "./steps";

const STEP_PAGES: Record<Step, { titleKey: TranslationKey; Page: ComponentType<StepProps> }> = {
  BUSINESS: { titleKey: "admin.onboarding.steps.business", Page: BusinessStep },
  TAX: { titleKey: "admin.onboarding.steps.tax", Page: TaxStep },
  BRANCH: { titleKey: "admin.onboarding.steps.branch", Page: BranchStep },
  REGISTER: { titleKey: "admin.onboarding.steps.register", Page: RegisterStep },
  PRODUCTS: { titleKey: "admin.onboarding.steps.products", Page: ProductsStep },
  STAFF: { titleKey: "admin.onboarding.steps.staff", Page: StaffStep },
};

const isStep = (value: unknown): value is Step => STEPS.includes(value as Step);

function statusOf(progress: Progress, step: Step): string {
  return progress.steps?.find((s) => s.step === step)?.status ?? "PENDING";
}

export function Wizard() {
  const { t } = useTranslation();
  const progress = useProgress();
  const record = useRecordStep();
  // The step on screen; until one is picked, the server's next pending step.
  const [picked, setPicked] = useState<Step | "SUMMARY" | null>(null);

  if (progress.isError) {
    const forbidden = progress.error instanceof ApiError && progress.error.problem.status === 403;
    return (
      <Frame>
        <div className="flex flex-col gap-4">
          <p role="alert" className="text-sm font-semibold text-fg">
            {t(forbidden ? "admin.onboarding.notYours" : "form.unexpected")}
          </p>
          <Link to="/" className="font-semibold text-primary-text hover:underline">
            {t("admin.onboarding.toDashboard")}
          </Link>
        </div>
      </Frame>
    );
  }
  if (!progress.data) {
    return (
      <Frame>
        <p className="text-sm text-fg-muted">{t("admin.signIn.loading")}</p>
      </Frame>
    );
  }
  const data = progress.data;
  const next = isStep(data.next) ? data.next : null;
  const current = picked ?? (data.finished || !next ? "SUMMARY" : next);

  async function done(step: Step, status: "DONE" | "SKIPPED") {
    const after = await record(step, status);
    const following = after && isStep(after.next) ? after.next : null;
    setPicked(after?.finished || !following ? "SUMMARY" : following);
  }

  const stepNumber = current === "SUMMARY" ? STEPS.length : STEPS.indexOf(current) + 1;
  return (
    <Frame
      side={<StepList progress={data} current={current} onPick={(step) => setPicked(step)} />}
      footer={
        current !== "SUMMARY" &&
        t("admin.onboarding.stepOf", { step: stepNumber, count: STEPS.length })
      }
    >
      {current === "SUMMARY" ? (
        <Summary progress={data} />
      ) : (
        (() => {
          const { Page } = STEP_PAGES[current];
          return <Page key={current} onDone={(status) => done(current, status)} />;
        })()
      )}
    </Frame>
  );
}

function Frame({
  children,
  side,
  footer,
}: {
  children: ReactNode;
  side?: ReactNode;
  footer?: ReactNode;
}) {
  const { t } = useTranslation();
  return (
    <div className="flex min-h-dvh flex-col bg-canvas">
      <header className="flex items-center justify-between gap-4 px-4 py-3 md:px-6">
        <h1 className="flex items-center gap-2 text-[15px] font-semibold text-fg">
          <span className="grid size-8 place-items-center rounded-button bg-primary text-on-primary">
            <Store size={18} aria-hidden />
          </span>
          {t("admin.onboarding.title")}
        </h1>
        <div className="flex items-center gap-3">
          <LanguageSwitch />
          <Link to="/" className="text-sm font-semibold text-primary-text hover:underline">
            {t("admin.onboarding.later")}
          </Link>
        </div>
      </header>
      <main className="flex flex-1 flex-col items-center gap-6 px-4 py-6 md:flex-row md:items-start md:justify-center md:py-10">
        {side && <aside className="w-full max-w-[560px] md:w-56 md:flex-none">{side}</aside>}
        <div className="flex w-full max-w-[560px] flex-col gap-5 rounded-card border border-divider bg-surface p-6 shadow-card md:p-8">
          {children}
        </div>
      </main>
      {footer && <footer className="pb-4 text-center text-xs text-fg-muted">{footer}</footer>}
    </div>
  );
}

function StepList({
  progress,
  current,
  onPick,
}: {
  progress: Progress;
  current: Step | "SUMMARY";
  onPick: (step: Step) => void;
}) {
  const { t } = useTranslation();
  return (
    <nav aria-label={t("admin.onboarding.title")} className="flex flex-col gap-3">
      <ol className="flex flex-wrap gap-1 md:flex-col">
        {STEPS.map((step) => {
          const status = statusOf(progress, step);
          const Icon = status === "DONE" ? Check : status === "SKIPPED" ? CircleDashed : Circle;
          return (
            <li key={step}>
              <button
                type="button"
                onClick={() => onPick(step)}
                aria-current={current === step ? "step" : undefined}
                className={cx(
                  "flex w-full items-center gap-2 rounded-button px-3 py-2 text-left text-sm",
                  current === step
                    ? "bg-primary-tint font-semibold text-primary-text"
                    : "text-fg hover:bg-hover",
                )}
              >
                <Icon
                  size={16}
                  aria-hidden
                  className={status === "DONE" ? "text-success" : "text-fg-muted"}
                />
                <span>{t(STEP_PAGES[step].titleKey)}</span>
                <span className="sr-only">
                  {" · "}
                  {t(
                    status === "DONE"
                      ? "admin.onboarding.done"
                      : status === "SKIPPED"
                        ? "admin.onboarding.skipped"
                        : "admin.onboarding.pending",
                  )}
                </span>
              </button>
            </li>
          );
        })}
      </ol>
      <p className="flex items-start gap-2 text-xs text-fg-muted max-md:hidden">
        <Clock size={14} aria-hidden className="mt-px flex-none" />
        {t("admin.onboarding.time")}
      </p>
    </nav>
  );
}

function Summary({ progress }: { progress: Progress }) {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const skipped = STEPS.filter((step) => statusOf(progress, step) === "SKIPPED");
  return (
    <>
      <div className="flex flex-col items-center gap-3 text-center">
        <span className="grid size-14 place-items-center rounded-full bg-success text-charcoal">
          <Check size={30} aria-hidden />
        </span>
        <h2 className="text-xl font-semibold text-fg">{t("admin.onboarding.summary.title")}</h2>
        <p className="text-sm text-fg-muted">{t("admin.onboarding.summary.lead")}</p>
      </div>
      {skipped.length > 0 && (
        <div className="rounded-control bg-subtle px-4 py-3 text-sm text-fg">
          {t("admin.onboarding.summary.skipped")}{" "}
          {skipped.map((step) => t(STEP_PAGES[step].titleKey)).join(", ")}
        </div>
      )}
      <Button variant="primary" size="lg" onClick={() => void navigate({ to: "/" })}>
        {t("admin.onboarding.toDashboard")}
      </Button>
    </>
  );
}

/** The dashboard's reminder while setup isn't finished (ADMA-03); nothing for anyone else. */
export function SetupCard() {
  const { t } = useTranslation();
  // Only someone who may set the shop up asks (ADMA-04); for anyone else the server says 403.
  const mayOpen = useSession().can({ anyOf: ["tenant.settings"], where: "all" });
  const progress = useProgress({ enabled: mayOpen });
  const data = progress.data;
  if (!data || data.finished !== false) return null;
  const done = (data.steps ?? []).filter((s) => s.status !== "PENDING").length;
  return (
    <section
      aria-labelledby="setup-card"
      className={cx(
        "flex flex-col gap-3 rounded-card border border-divider bg-surface p-5 shadow-card",
        "sm:flex-row sm:items-center sm:justify-between",
      )}
    >
      <div className="flex flex-col gap-1">
        <h2 id="setup-card" className="text-base font-semibold text-fg">
          {t("admin.onboarding.card.title")}
        </h2>
        <p className="text-sm text-fg-muted">
          {t("admin.onboarding.card.progress", { done, count: STEPS.length })}
        </p>
      </div>
      <Link
        to="/onboarding"
        className="inline-flex h-10 items-center justify-center rounded-button bg-primary px-4 text-sm font-semibold text-on-primary hover:bg-primary-hover"
      >
        {t("admin.onboarding.card.continue")}
      </Link>
    </section>
  );
}
