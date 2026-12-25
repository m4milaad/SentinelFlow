import type { ReactNode } from "react";
import { cn } from "@/lib/utils";

export interface Figure {
  label: string;
  value: ReactNode;
  tone?: "allowed" | "denied";
  note?: ReactNode;
}

/** A row of key figures, separated by space instead of one card each. */
export const Figures = ({ items, className }: { items: Figure[]; className?: string }) => (
  <dl className={cn("flex flex-wrap gap-x-12 gap-y-5", className)}>
    {items.map(({ label, value, tone, note }) => (
      <div key={label} className="flex min-w-24 flex-col">
        <dt className="text-sm text-muted-foreground">{label}</dt>
        <dd
          className={cn(
            "text-2xl font-semibold",
            tone === "allowed" && "text-allowed",
            tone === "denied" && "text-denied",
          )}
        >
          {value}
        </dd>
        {note && <dd className="text-sm text-muted-foreground">{note}</dd>}
      </div>
    ))}
  </dl>
);
