// Form controls the wizard needs beyond @retailos/ui's text field: a choice of options as large
// buttons, and a native select, both styled like the rest of the app (ADMA-03).
import { cx } from "@retailos/ui";
import { useId, type ReactNode } from "react";

export interface ChoiceOption<Value extends string> {
  value: Value;
  label: ReactNode;
  detail?: ReactNode;
}

/** Radio buttons drawn as cards; arrow keys move between them, as with any radio group. */
export function Choice<Value extends string>({
  label,
  name,
  value,
  options,
  onChange,
}: {
  label: ReactNode;
  name: string;
  value: Value;
  options: ChoiceOption<Value>[];
  onChange: (value: Value) => void;
}) {
  return (
    <fieldset className="flex flex-col gap-2">
      <legend className="mb-1.5 text-[13px] font-medium text-fg-muted">{label}</legend>
      {options.map((option) => (
        <label
          key={option.value}
          className={cx(
            "flex cursor-pointer items-start gap-3 rounded-control border p-3 text-sm",
            value === option.value
              ? "border-2 border-primary bg-primary-tint p-[11px]"
              : "border-border bg-surface hover:bg-hover",
          )}
        >
          <input
            type="radio"
            name={name}
            value={option.value}
            checked={value === option.value}
            onChange={() => onChange(option.value)}
            className="mt-0.5 size-4 accent-primary"
          />
          <span className="flex flex-col gap-0.5">
            <b className="font-semibold text-fg">{option.label}</b>
            {option.detail && <span className="text-fg-muted">{option.detail}</span>}
          </span>
        </label>
      ))}
    </fieldset>
  );
}

export function SelectField({
  label,
  value,
  onChange,
  children,
  hideLabel = false,
  disabled = false,
}: {
  label: ReactNode;
  value: string;
  onChange: (value: string) => void;
  children: ReactNode;
  /** The label for screen readers only, where a row's heading already says it (A-82). */
  hideLabel?: boolean;
  disabled?: boolean;
}) {
  const id = useId();
  return (
    <div className="flex min-w-0 flex-col gap-1.5">
      <label
        htmlFor={id}
        className={cx("text-[13px] font-medium text-fg-muted", hideLabel && "sr-only")}
      >
        {label}
      </label>
      <select
        id={id}
        value={value}
        disabled={disabled}
        onChange={(event) => onChange(event.target.value)}
        className="h-11 rounded-control border border-border bg-surface px-3 text-[15px] text-fg outline-none focus:border-2 focus:border-primary focus:px-[11px] disabled:bg-subtle disabled:text-fg-muted"
      >
        {children}
      </select>
    </div>
  );
}
