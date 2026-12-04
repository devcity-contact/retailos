import { Slot } from "radix-ui";
import type { ComponentProps } from "react";
import { cx } from "./cx";

const variants = {
  /** The one main action of a screen (Pay, Save, Post). */
  primary: "bg-primary text-on-primary hover:bg-primary-hover active:bg-primary-pressed",
  secondary: "border border-border bg-surface text-fg hover:bg-hover",
  ghost: "text-fg hover:bg-hover",
  /** Destructive and confirmed in a dialog (ConfirmDialog only, ../Doc/ui-design.html). */
  danger: "bg-error-text text-on-primary hover:brightness-95",
  "danger-outline": "border border-error-text bg-surface text-error-text hover:bg-error-tint",
} as const;

const sizes = {
  sm: "h-10 px-3.5 text-sm",
  md: "h-12 px-[18px] text-[15px]",
  lg: "h-14 px-6 text-base",
  /** Keypad keys and the register's Pay button. */
  xl: "h-16 px-8 text-lg",
} as const;

export type ButtonVariant = keyof typeof variants;
export type ButtonSize = keyof typeof sizes;

export interface ButtonProps extends ComponentProps<"button"> {
  variant?: ButtonVariant;
  size?: ButtonSize;
  /** Full width of its container. */
  block?: boolean;
  /** Keyboard shortcut shown as a key cap, e.g. "F10". The app still handles the key itself. */
  shortcut?: string;
  /** Render the single child (e.g. a router Link) with the button's look instead of a <button>. */
  asChild?: boolean;
}

/** Button sizes sm/md/lg/xl and the prototype's variants (../Doc/ui-design.html#components). */
export function Button({
  variant = "secondary",
  size = "md",
  block = false,
  shortcut,
  asChild = false,
  className,
  children,
  type,
  ...props
}: ButtonProps) {
  const Component = asChild ? Slot.Root : "button";
  return (
    <Component
      // A <button> inside a form submits it by default; ours only does when asked.
      type={asChild ? undefined : (type ?? "button")}
      className={cx(
        "inline-flex select-none items-center justify-center gap-2 whitespace-nowrap rounded-button font-semibold",
        "transition-[transform,background-color] duration-150 active:scale-[.98]",
        "disabled:cursor-not-allowed disabled:opacity-45 disabled:active:scale-100",
        variants[variant],
        sizes[size],
        block && "w-full",
        className,
      )}
      {...props}
    >
      {asChild ? (
        children
      ) : (
        <>
          {children}
          {shortcut && (
            <kbd
              className={cx(
                "rounded-badge border px-1.5 py-0.5 font-mono text-[11px]/[14px] font-medium",
                variant === "primary"
                  ? "border-transparent bg-primary-hover text-on-primary"
                  : "border-border bg-subtle text-fg-muted",
              )}
            >
              {shortcut}
            </kbd>
          )}
        </>
      )}
    </Component>
  );
}
