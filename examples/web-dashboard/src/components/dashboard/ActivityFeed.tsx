import { Section } from "@/components/Section";
import { formatTime } from "@/lib/format";
import type { KeyActivity } from "@/lib/traffic";

const SHOWN = 8;

export const ActivityFeed = ({ activity }: { activity: KeyActivity[] }) => (
  <Section title="Latest traffic">
    {activity.length === 0 ? (
      <p className="text-sm text-muted-foreground">Nothing since you opened this page. It checks every 5 seconds.</p>
    ) : (
      <ol className="divide-y text-sm">
        {activity.slice(0, SHOWN).map((entry) => (
          <li key={`${entry.at}-${entry.key}`} className="flex items-baseline gap-3 py-2.5 tabular-nums">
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
  </Section>
);
