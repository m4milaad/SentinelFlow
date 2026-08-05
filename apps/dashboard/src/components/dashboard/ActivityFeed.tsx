import { useRef } from "react";
import { Section } from "@/components/Section";
import { formatTime } from "@/lib/format";
import { canAnimate, gsap, useGSAP } from "@/lib/motion";
import type { KeyActivity } from "@/lib/traffic";

const SHOWN = 8;

export const ActivityFeed = ({ activity }: { activity: KeyActivity[] }) => {
  const box = useRef<HTMLDivElement>(null);
  const newest = activity[0]?.at ?? 0;
  const seen = useRef(newest);

  // New rows push the list down, rejected ones light up. What was there when the page opened stays still
  useGSAP(
    () => {
      const added = gsap.utils.toArray<HTMLElement>("li").filter((row) => Number(row.dataset.at) > seen.current);
      seen.current = newest;
      if (added.length === 0 || !canAnimate()) return;
      gsap.from(added, { height: 0, paddingBlock: 0, opacity: 0, duration: 0.45, ease: "power2.out", clearProps: "all" });
      const flashes = added.flatMap((row) => [...row.querySelectorAll("[data-flash]")]);
      if (flashes.length > 0) gsap.fromTo(flashes, { opacity: 0.25 }, { opacity: 0, duration: 1.6, delay: 0.3 });
    },
    { scope: box, dependencies: [newest] },
  );

  return (
    <Section title="Latest traffic">
      <div ref={box}>
        {activity.length === 0 ? (
          <p className="text-sm text-muted-foreground">Nothing since you opened this page. It checks every 5 seconds.</p>
        ) : (
          <ol className="divide-y text-sm">
            {activity.slice(0, SHOWN).map((entry) => (
              <li
                key={`${entry.at}-${entry.key}`}
                data-at={entry.at}
                className="relative flex items-baseline gap-3 overflow-hidden py-2.5 tabular-nums"
              >
                {entry.rejected > 0 && (
                  <span data-flash className="pointer-events-none absolute inset-0 rounded bg-denied opacity-0" aria-hidden="true" />
                )}
                <span className="min-w-0 flex-1 truncate font-medium" title={entry.key}>
                  {entry.key}
                </span>
                {entry.allowed > 0 && <span>{entry.allowed.toLocaleString()} allowed</span>}
                {entry.rejected > 0 && (
                  <span className="text-denied">{entry.rejected.toLocaleString()} rejected</span>
                )}
                <time className="text-muted-foreground" dateTime={new Date(entry.at).toISOString()}>
                  {formatTime(entry.at)}
                </time>
              </li>
            ))}
          </ol>
        )}
      </div>
    </Section>
  );
};
