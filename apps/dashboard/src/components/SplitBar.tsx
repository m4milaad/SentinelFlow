interface SplitBarProps {
  allowed: number;
  rejected: number;
}

/** Share of allowed and rejected requests. The numbers must stand next to it as text. */
export const SplitBar = ({ allowed, rejected }: SplitBarProps) => {
  const total = allowed + rejected;
  return (
    <div className="flex h-2 w-full gap-0.5 overflow-hidden rounded-[2px] bg-muted" aria-hidden="true">
      {allowed > 0 && <div className="min-w-0.5 bg-allowed transition-[width] duration-700" style={{ width: `${(allowed / total) * 100}%` }} />}
      {rejected > 0 && <div className="min-w-0.5 bg-denied transition-[width] duration-700" style={{ width: `${(rejected / total) * 100}%` }} />}
    </div>
  );
};
