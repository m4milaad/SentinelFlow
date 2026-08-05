import { ArrowDown, ArrowUp } from "lucide-react";
import type { ReactNode } from "react";
import { cn } from "@/lib/utils";

interface DeltaProps {
  /** Percent, or null when there is nothing to compare with yet */
  change: number | null;
  /** Set when growth is a problem, such as more rejections */
  upIsBad?: boolean;
}

export const Delta = ({ change, upIsBad = false }: DeltaProps) => {
  if (change === null) return null;
  const rounded = Math.round(change * 10) / 10;
  if (rounded === 0) return <span className="text-sm text-muted-foreground">No change</span>;
  const isUp = rounded > 0;
  const Arrow = isUp ? ArrowUp : ArrowDown;
  return (
    <span
      className={cn(
        "flex items-center gap-1.5 text-sm tabular-nums",
        isUp === upIsBad ? "text-denied" : "text-up",
      )}
    >
      <span className="rounded-full bg-current p-0.5">
        <Arrow className="h-2.5 w-2.5 text-card" strokeWidth={3.5} aria-hidden="true" />
      </span>
      <span className="sr-only">{isUp ? "Up" : "Down"}</span>
      {Math.abs(rounded).toLocaleString()}%
    </span>
  );
};

interface StatCardProps extends Partial<DeltaProps> {
  label: string;
  value: ReactNode;
  note?: ReactNode;
}

export const StatCard = ({ label, value, note, change = null, upIsBad }: StatCardProps) => (
  <div className="flex flex-col gap-5 rounded-2xl bg-card p-5 sm:p-6">
    <div className="flex min-h-5 items-center justify-between gap-3">
      <h2 className="text-sm text-muted-foreground">{label}</h2>
      <Delta change={change} upIsBad={upIsBad} />
    </div>
    <p className="flex flex-wrap items-baseline gap-x-2.5 gap-y-1">
      <span className="text-3xl font-semibold tabular-nums tracking-tight">{value}</span>
      {note && <span className="text-sm text-muted-foreground">{note}</span>}
    </p>
  </div>
);
