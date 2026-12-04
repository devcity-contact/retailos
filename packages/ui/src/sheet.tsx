import { useTranslation } from "@retailos/i18n";
import { X } from "lucide-react";
import { Dialog as DialogPrimitive } from "radix-ui";
import type { ComponentProps, ReactNode } from "react";
import { cx } from "./cx";

/**
 * A panel that slides in from the side (Radix dialog): the admin's menu on a phone, and side panels
 * such as a sale's details. Focus is trapped inside, and Esc, the close button or a tap outside closes
 * it. The register's BottomSheet comes with the register.
 */
export const Sheet = DialogPrimitive.Root;
export const SheetTrigger = DialogPrimitive.Trigger;
export const SheetClose = DialogPrimitive.Close;

const sides = {
  left: "inset-y-0 left-0 w-[min(300px,calc(100%-48px))] rounded-r-modal motion-safe:animate-slide-from-left",
  right:
    "inset-y-0 right-0 w-[min(420px,100%)] rounded-l-modal motion-safe:animate-slide-from-right",
} as const;

export interface SheetContentProps extends Omit<
  ComponentProps<typeof DialogPrimitive.Content>,
  "title"
> {
  side?: keyof typeof sides;
  /** Named for screen readers; shown only when `showTitle` is set. */
  title: ReactNode;
  showTitle?: boolean;
  /** Accessible name of the close button; "Close" in the user's language by default. */
  closeLabel?: string;
}

export function SheetContent({
  side = "left",
  title,
  showTitle = false,
  closeLabel,
  className,
  children,
  ...props
}: SheetContentProps) {
  const { t } = useTranslation();
  return (
    <DialogPrimitive.Portal>
      <DialogPrimitive.Overlay className="fixed inset-0 z-50 bg-scrim motion-safe:animate-fade" />
      <DialogPrimitive.Content
        aria-describedby={undefined}
        className={cx(
          "fixed z-50 flex flex-col gap-4 overflow-y-auto bg-surface p-4 text-fg shadow-modal outline-none",
          sides[side],
          className,
        )}
        {...props}
      >
        <div className="flex items-center gap-3">
          <DialogPrimitive.Title
            className={cx("m-0 flex-1 text-lg font-semibold", !showTitle && "sr-only")}
          >
            {title}
          </DialogPrimitive.Title>
          <DialogPrimitive.Close
            aria-label={closeLabel ?? t("ui.close")}
            className="ml-auto grid size-10 flex-none place-items-center rounded-full text-fg-muted hover:bg-hover hover:text-fg"
          >
            <X aria-hidden size={20} />
          </DialogPrimitive.Close>
        </div>
        {children}
      </DialogPrimitive.Content>
    </DialogPrimitive.Portal>
  );
}
