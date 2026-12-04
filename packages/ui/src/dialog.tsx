import { useTranslation } from "@retailos/i18n";
import { X } from "lucide-react";
import { Dialog as DialogPrimitive } from "radix-ui";
import type { ComponentProps, ReactNode } from "react";
import { cx } from "./cx";

/**
 * A modal dialog (Radix): focus moves in and is trapped, Esc and the close button close it, and
 * focus returns to the trigger. Routine actions never need one (U1 in ../Doc/ui-design.html); use
 * it for forms and for confirming destructive actions.
 *
 *   <Dialog>
 *     <DialogTrigger asChild><Button>Edit</Button></DialogTrigger>
 *     <DialogContent title="Edit product">…<DialogClose asChild><Button>Cancel</Button></DialogClose></DialogContent>
 *   </Dialog>
 */
export const Dialog = DialogPrimitive.Root;
export const DialogTrigger = DialogPrimitive.Trigger;
export const DialogClose = DialogPrimitive.Close;

export interface DialogContentProps extends Omit<
  ComponentProps<typeof DialogPrimitive.Content>,
  "title"
> {
  title: ReactNode;
  /** One line under the title; screen readers read it when the dialog opens. */
  description?: ReactNode;
  /** 1000 px instead of 520 px, for tables and two-column forms. */
  wide?: boolean;
  /** Accessible name of the close button; "Close" in the user's language by default. */
  closeLabel?: string;
}

export function DialogContent({
  title,
  description,
  wide = false,
  closeLabel,
  className,
  children,
  ...props
}: DialogContentProps) {
  const { t } = useTranslation();
  return (
    <DialogPrimitive.Portal>
      <DialogPrimitive.Overlay className="fixed inset-0 z-50 bg-scrim backdrop-blur-[4px] motion-safe:animate-fade" />
      <DialogPrimitive.Content
        // Without a description, tell Radix there is none rather than leaving the link dangling.
        {...(description ? {} : { "aria-describedby": undefined })}
        className={cx(
          "fixed left-1/2 top-1/2 z-50 flex max-h-[calc(100vh-32px)] -translate-x-1/2 -translate-y-1/2 flex-col gap-5",
          "overflow-auto rounded-modal bg-surface p-7 text-fg shadow-modal outline-none motion-safe:animate-pop",
          wide ? "w-[min(1000px,calc(100%-32px))]" : "w-[min(520px,calc(100%-32px))]",
          className,
        )}
        {...props}
      >
        <div className="flex items-start gap-3">
          <div className="flex-1">
            <DialogPrimitive.Title className="m-0 text-2xl/8 font-semibold tracking-[-.01em]">
              {title}
            </DialogPrimitive.Title>
            {description && (
              <DialogPrimitive.Description className="mt-1 text-[13px] text-fg-muted">
                {description}
              </DialogPrimitive.Description>
            )}
          </div>
          <DialogPrimitive.Close
            aria-label={closeLabel ?? t("ui.close")}
            className="grid size-10 flex-none place-items-center rounded-full text-fg-muted hover:bg-hover hover:text-fg"
          >
            <X aria-hidden size={20} />
          </DialogPrimitive.Close>
        </div>
        {children}
      </DialogPrimitive.Content>
    </DialogPrimitive.Portal>
  );
}

/** A row of buttons at the bottom of a dialog, the main action last. */
export function DialogFooter({ className, ...props }: ComponentProps<"div">) {
  return <div className={cx("flex flex-wrap justify-end gap-3", className)} {...props} />;
}
