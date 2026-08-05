import { useId } from "react";
import { Area, AreaChart, CartesianGrid, ResponsiveContainer, Tooltip, XAxis, YAxis } from "recharts";
import { formatRate, formatTime } from "@/lib/format";
import type { Sample } from "@/lib/traffic";

interface CursorProps {
  points?: { x: number; y: number }[];
  payload?: { payload: Sample }[];
  formatAt: (at: number) => string;
}

/** Vertical line with the time as a pill on the axis */
const Cursor = ({ points, payload, formatAt }: CursorProps) => {
  if (!points || !payload?.length) return null;
  const [top, bottom] = points;
  const label = formatAt(payload[0].payload.at);
  const width = label.length * 7.5 + 28;
  return (
    <g>
      <line x1={top.x} x2={top.x} y1={top.y} y2={bottom.y} stroke="hsl(var(--foreground))" />
      <rect x={top.x - width / 2} y={bottom.y + 4} width={width} height={30} rx={15} fill="hsl(var(--primary))" />
      <text x={top.x} y={bottom.y + 24} textAnchor="middle" fontSize={13} fill="hsl(var(--primary-foreground))">
        {label}
      </text>
    </g>
  );
};

const Values = ({ active, payload }: { active?: boolean; payload?: { payload: Sample }[] }) => {
  if (!active || !payload?.length) return null;
  const { allowed, rejected } = payload[0].payload;
  return (
    <dl className="grid grid-cols-[auto_1fr_auto] items-center gap-x-2.5 gap-y-1 rounded-lg bg-popover/90 px-3 py-2 text-sm backdrop-blur-sm">
      <span className="h-2.5 w-2.5 rounded-full bg-allowed" aria-hidden="true" />
      <dt>Allowed</dt>
      <dd className="ml-3 text-right font-medium">{formatRate(allowed)}</dd>
      <span className="h-2.5 w-2.5 rounded-full bg-denied" aria-hidden="true" />
      <dt>Rejected</dt>
      <dd className="ml-3 text-right font-medium">{formatRate(rejected)}</dd>
    </dl>
  );
};

interface TrafficChartProps {
  samples: Sample[];
  height?: number;
  formatAt?: (at: number) => string;
  /** Top of the scale, the same for charts that are compared with each other */
  max?: number;
}

/** Allowed and rejected requests over time. */
export const TrafficChart = ({ samples, height = 280, formatAt = formatTime, max }: TrafficChartProps) => {
  const id = useId().replace(/:/g, "");

  if (samples.length < 2) {
    return (
      <div className="grid place-items-center text-sm text-muted-foreground" style={{ height }}>
        The chart starts with the next few measurements
      </div>
    );
  }

  const peak = (name: "allowed" | "rejected") => formatRate(Math.max(...samples.map((s) => s[name])));

  return (
    <div role="img" aria-label={`Traffic over time. Peak allowed ${peak("allowed")}, peak rejected ${peak("rejected")}.`}>
      <ResponsiveContainer width="100%" height={height}>
        <AreaChart data={samples} margin={{ top: 8, right: 8, bottom: 8, left: 0 }}>
          <defs>
            {(["allowed", "denied"] as const).map((tone) => (
              <linearGradient key={tone} id={`${id}-${tone}`} x1="0" y1="0" x2="0" y2="1">
                <stop offset="0" stopColor={`hsl(var(--${tone}))`} stopOpacity={0.3} />
                <stop offset="1" stopColor={`hsl(var(--${tone}))`} stopOpacity={0} />
              </linearGradient>
            ))}
          </defs>
          <CartesianGrid vertical={false} stroke="hsl(var(--border))" strokeDasharray="4 6" />
          <XAxis
            dataKey="at"
            type="number"
            domain={["dataMin", "dataMax"]}
            tickFormatter={formatAt}
            tickLine={false}
            axisLine={false}
            tickMargin={12}
            height={38}
            minTickGap={70}
            fontSize={13}
          />
          <YAxis
            domain={[0, max ?? "auto"]}
            tickFormatter={(value: number) => value.toLocaleString(undefined, { notation: "compact" })}
            tickLine={false}
            axisLine={false}
            width={44}
            tickCount={5}
            fontSize={13}
          />
          <Area
            dataKey="allowed"
            stroke="hsl(var(--allowed))"
            strokeWidth={1.75}
            fill={`url(#${id}-allowed)`}
            isAnimationActive={false}
          />
          <Area
            dataKey="rejected"
            stroke="hsl(var(--denied))"
            strokeWidth={1.75}
            fill={`url(#${id}-denied)`}
            isAnimationActive={false}
          />
          <Tooltip content={<Values />} cursor={<Cursor formatAt={formatAt} />} isAnimationActive={false} />
        </AreaChart>
      </ResponsiveContainer>
    </div>
  );
};

export const TrafficLegend = () => (
  <span className="flex gap-4 text-sm">
    <span className="flex items-center gap-2">
      <span className="h-2.5 w-2.5 rounded-[3px] bg-allowed" aria-hidden="true" />
      Allowed
    </span>
    <span className="flex items-center gap-2">
      <span className="h-2.5 w-2.5 rounded-[3px] bg-denied" aria-hidden="true" />
      Rejected
    </span>
  </span>
);
