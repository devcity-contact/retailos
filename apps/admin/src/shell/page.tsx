// The parts the settings pages are built from (ADMA-05 to ADMA-07): a card with a heading and an
// optional action, a muted note, and an action's refusal with its reference (OBS-02).
import { useTranslation } from "@retailos/i18n";
import { errorReference } from "@retailos/ui";
import { useState, type ReactNode } from "react";
import { problemText } from "../problems";

export function Card({
  title,
  action,
  children,
}: {
  title: string;
  action?: ReactNode;
  children: ReactNode;
}) {
  const id = `card-${title.replace(/\W+/g, "-").toLowerCase()}`;
  return (
    <section
      aria-labelledby={id}
      className="flex flex-col gap-4 rounded-card border border-divider bg-surface p-5 shadow-card md:p-6"
    >
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h2 id={id} className="text-base font-semibold text-fg">
          {title}
        </h2>
        {action}
      </div>
      {children}
    </section>
  );
}

export function Note({ children }: { children: ReactNode }) {
  return <p className="text-sm text-fg-muted">{children}</p>;
}

export interface ShownProblem {
  text: string;
  reference?: string;
}

/** An action's refusal, with the request id to quote to support (OBS-02). */
export function Problem({ error }: { error: ShownProblem | null }) {
  const { t } = useTranslation();
  if (!error) return null;
  return (
    <p role="alert" className="text-sm font-semibold text-error-text">
      {error.text}
      {error.reference && (
        <span className="block text-xs font-normal text-fg-muted">
          {t("form.reference", { id: error.reference })}
        </span>
      )}
    </p>
  );
}

/** The refusal to show for a failed action, set from what it threw; null when there is none. */
export function useProblem() {
  const { t } = useTranslation();
  const [error, setError] = useState<ShownProblem | null>(null);
  const show = (failure: unknown) => {
    const reference = errorReference(failure);
    setError({
      text: problemText(failure) ?? t("form.unexpected"),
      ...(reference ? { reference } : {}),
    });
  };
  return [error, show, () => setError(null)] as const;
}
