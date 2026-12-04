import type { ComponentProps } from "react";
import { cx } from "./cx";

/**
 * A plain data table in the prototype's style: a card with an uppercase header row and hover rows.
 * Sorting, filtering, virtual rows and the mobile card view belong to DataTable (TanStack Table),
 * which builds on these parts.
 */
export function Table({ className, ...props }: ComponentProps<"table">) {
  return (
    <div className="overflow-x-auto rounded-card border border-divider bg-surface shadow-card">
      <table className={cx("w-full border-collapse text-sm", className)} {...props} />
    </div>
  );
}

export function TableHeader(props: ComponentProps<"thead">) {
  return <thead {...props} />;
}

export function TableBody({ className, ...props }: ComponentProps<"tbody">) {
  return <tbody className={cx("[&>tr:last-child]:border-0", className)} {...props} />;
}

export interface TableRowProps extends ComponentProps<"tr"> {
  /** A picked row (checkbox or keyboard selection): tinted, and announced as selected. */
  selected?: boolean;
}

export function TableRow({ selected, className, ...props }: TableRowProps) {
  return (
    <tr
      aria-selected={selected}
      className={cx(
        "border-b border-divider",
        selected ? "bg-primary-tint" : "hover:bg-hover",
        className,
      )}
      {...props}
    />
  );
}

interface CellProps {
  /** Money and quantities: right-aligned, semibold, tabular digits. */
  numeric?: boolean;
}

export function TableHead({ numeric, className, ...props }: ComponentProps<"th"> & CellProps) {
  return (
    <th
      scope="col"
      className={cx(
        "bg-subtle px-4 py-2.5 text-xs font-semibold uppercase tracking-[.06em] text-fg-muted",
        numeric ? "text-right" : "text-left",
        className,
      )}
      {...props}
    />
  );
}

export function TableCell({ numeric, className, ...props }: ComponentProps<"td"> & CellProps) {
  return (
    <td
      className={cx("px-4 py-2.5", numeric && "text-right font-semibold tabular-nums", className)}
      {...props}
    />
  );
}
