import { useId, type ComponentProps, type ReactNode } from "react";
import { cx } from "./cx";

export interface TextFieldProps extends ComponentProps<"input"> {
  /** Always visible: placeholders are not labels. */
  label: ReactNode;
  /** Extra help under the field. */
  hint?: ReactNode;
  /** The error for this field, e.g. from a VAL-001 response; marks the input invalid. */
  error?: ReactNode;
}

/** A labelled text input with an optional hint and error, linked for screen readers. */
export function TextField({ label, hint, error, id, className, ...props }: TextFieldProps) {
  const generatedId = useId();
  const inputId = id ?? generatedId;
  const hintId = hint ? `${inputId}-hint` : undefined;
  const errorId = error ? `${inputId}-error` : undefined;
  const describedBy = [errorId, hintId].filter(Boolean).join(" ") || undefined;

  return (
    <div className={cx("flex flex-col gap-1.5", className)}>
      <label htmlFor={inputId} className="text-[13px] font-medium text-fg-muted">
        {label}
      </label>
      <input
        id={inputId}
        aria-invalid={error ? true : undefined}
        aria-describedby={describedBy}
        className={cx(
          "h-11 rounded-control border border-border bg-surface px-3 text-[15px] text-fg outline-none",
          "placeholder:text-fg-faint focus:border-2 focus:border-primary focus:px-[11px]",
          "aria-invalid:border-error-text read-only:bg-subtle read-only:text-fg-muted",
          "disabled:cursor-not-allowed disabled:opacity-60",
        )}
        {...props}
      />
      {error && (
        <p id={errorId} className="text-xs font-semibold text-error-text">
          {error}
        </p>
      )}
      {hint && (
        <p id={hintId} className="text-xs text-fg-muted">
          {hint}
        </p>
      )}
    </div>
  );
}
