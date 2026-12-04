import { useTranslation } from "@retailos/i18n";
import { Check, Info, X } from "lucide-react";
import { Toast as ToastPrimitive } from "radix-ui";
import { createContext, useCallback, useContext, useState, type ReactNode } from "react";
import { cx } from "./cx";

export type ToastTone = "success" | "error" | "info";

export interface ToastOptions {
  title: ReactNode;
  description?: ReactNode;
  tone?: ToastTone;
  /** One action, typically Undo: the register offers undo instead of "Are you sure?" (U1). */
  action?: {
    label: string;
    /** What the action does, for screen readers that can't reach the toast in time. */
    altText: string;
    onClick: () => void;
  };
  /** Milliseconds before it hides; 5 s by default. */
  duration?: number;
}

type ShowToast = (toast: ToastOptions) => void;

const ToastContext = createContext<ShowToast | null>(null);

const icons = {
  success: { icon: Check, className: "bg-success text-charcoal" },
  error: { icon: X, className: "bg-error text-on-primary" },
  info: { icon: Info, className: "bg-primary text-on-primary" },
} as const;

export interface ToastProviderProps {
  children: ReactNode;
  /**
   * Accessible name of the toast region; {hotkey} becomes the key that moves focus there. Alt+N,
   * because the register's F-keys (F8 is Return) are taken (../Doc/ui-design.html). In the user's
   * language by default.
   */
  label?: string;
}

/** Wrap the app once; then call useToast() anywhere below it. Toasts stack at the bottom centre. */
export function ToastProvider({ children, label }: ToastProviderProps) {
  const { t } = useTranslation();
  const [toasts, setToasts] = useState<(ToastOptions & { id: number })[]>([]);

  const show = useCallback<ShowToast>((toast) => {
    setToasts((current) => [...current, { ...toast, id: Date.now() + Math.random() }]);
  }, []);
  const remove = useCallback((id: number) => {
    setToasts((current) => current.filter((toast) => toast.id !== id));
  }, []);

  return (
    <ToastContext.Provider value={show}>
      <ToastPrimitive.Provider duration={5000} swipeDirection="down">
        {children}
        {toasts.map(({ id, title, description, tone = "success", action, duration }) => {
          const { icon: Icon, className } = icons[tone];
          return (
            <ToastPrimitive.Root
              key={id}
              duration={duration}
              // Errors interrupt screen readers; other news waits its turn.
              type={tone === "error" ? "foreground" : "background"}
              onOpenChange={(open) => {
                if (!open) remove(id);
              }}
              className={cx(
                "pointer-events-auto flex items-center gap-3 rounded-button bg-inverse px-4 py-3",
                "text-sm font-semibold text-inverse-fg shadow-modal motion-safe:animate-rise",
              )}
            >
              <span
                aria-hidden
                className={cx(
                  "grid size-[22px] flex-none place-items-center rounded-full",
                  className,
                )}
              >
                <Icon size={14} strokeWidth={3} />
              </span>
              <div className="flex flex-col">
                <ToastPrimitive.Title>{title}</ToastPrimitive.Title>
                {description && (
                  <ToastPrimitive.Description className="font-normal opacity-80">
                    {description}
                  </ToastPrimitive.Description>
                )}
              </div>
              {action && (
                <ToastPrimitive.Action
                  altText={action.altText}
                  onClick={action.onClick}
                  className="ml-2 font-semibold text-inverse-accent hover:underline"
                >
                  {action.label}
                </ToastPrimitive.Action>
              )}
            </ToastPrimitive.Root>
          );
        })}
        <ToastPrimitive.Viewport
          hotkey={["altKey", "KeyN"]}
          label={label ?? t("ui.notifications")}
          className="pointer-events-none fixed bottom-6 left-1/2 z-60 m-0 flex w-max max-w-[calc(100vw-32px)] -translate-x-1/2 list-none flex-col items-center gap-2 p-0 outline-none"
        />
      </ToastPrimitive.Provider>
    </ToastContext.Provider>
  );
}

/** Shows a toast: toast({ title: "Product saved" }) or with tone "error" and an Undo action. */
export function useToast(): ShowToast {
  const show = useContext(ToastContext);
  if (!show) {
    throw new Error("useToast() needs a <ToastProvider> above it.");
  }
  return show;
}
