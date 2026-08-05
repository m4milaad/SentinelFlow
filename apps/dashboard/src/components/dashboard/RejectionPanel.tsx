import { Bar, BarChart, ResponsiveContainer, Tooltip, XAxis } from "recharts";
import { Section } from "@/components/Section";
import { TrafficLegend } from "@/components/TrafficChart";
import { formatPercent } from "@/lib/format";
import type { SystemMetrics } from "@/services/rateLimiterApi";

const shorten = (key: string) => (key.length > 12 ? `${key.slice(0, 11)}…` : key);

export const RejectionPanel = ({ metrics }: { metrics: SystemMetrics | null }) => {
  const allowed = metrics?.totalAllowedRequests ?? 0;
  const rejected = metrics?.totalDeniedRequests ?? 0;
  const data = Object.entries(metrics?.keyMetrics ?? {})
    .map(([key, m]) => ({ key, Allowed: m.allowedRequests, Rejected: m.deniedRequests }))
    .sort((a, b) => b.Allowed + b.Rejected - (a.Allowed + a.Rejected))
    .slice(0, 6);

  return (
    <Section title="Busiest keys">
      <p className="flex flex-wrap items-baseline gap-x-2.5">
        <span className="text-3xl font-semibold tabular-nums tracking-tight">
          {formatPercent(rejected, allowed + rejected)}
        </span>
        <span className="text-sm text-muted-foreground">of all requests rejected since the server started</span>
      </p>
      <div className="mb-6 mt-2">
        <TrafficLegend />
      </div>
      {data.length === 0 ? (
        <p className="text-sm text-muted-foreground">No requests yet.</p>
      ) : (
        <div role="img" aria-label="Allowed and rejected requests of the busiest keys. The table below has the numbers.">
          <ResponsiveContainer width="100%" height={210}>
            <BarChart data={data} barGap={3} barCategoryGap="30%" margin={{ top: 0, right: 0, bottom: 0, left: 0 }}>
              <XAxis dataKey="key" tickFormatter={shorten} tickLine={false} axisLine={false} fontSize={12} interval={0} />
              <Tooltip
                cursor={{ fill: "hsl(var(--accent))" }}
                contentStyle={{
                  backgroundColor: "hsl(var(--popover))",
                  border: "none",
                  borderRadius: "var(--radius)",
                }}
                itemStyle={{ color: "hsl(var(--popover-foreground))" }}
                isAnimationActive={false}
              />
              <Bar dataKey="Allowed" fill="hsl(var(--allowed))" radius={2} maxBarSize={12} isAnimationActive={false} />
              <Bar dataKey="Rejected" fill="hsl(var(--denied))" radius={2} maxBarSize={12} isAnimationActive={false} />
            </BarChart>
          </ResponsiveContainer>
        </div>
      )}
    </Section>
  );
};
