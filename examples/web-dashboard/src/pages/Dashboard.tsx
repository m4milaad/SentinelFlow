import { useEffect, useState } from "react";
import { AnimatedNumber } from "@/components/AnimatedNumber";
import { ActivityFeed } from "@/components/dashboard/ActivityFeed";
import { ExpiringKeys } from "@/components/dashboard/ExpiringKeys";
import { KeysAtLimit } from "@/components/dashboard/KeysAtLimit";
import { KeysPanel } from "@/components/dashboard/KeysPanel";
import { RejectionPanel } from "@/components/dashboard/RejectionPanel";
import { PageHeader } from "@/components/layout/PageHeader";
import { Section } from "@/components/Section";
import { Delta, StatCard } from "@/components/StatCard";
import { TrafficChart, TrafficLegend } from "@/components/TrafficChart";
import { useApp } from "@/contexts/AppContext";
import { dashboardShortcuts, useKeyboardShortcuts } from "@/hooks/useKeyboardShortcuts";
import { formatPercent, formatRate } from "@/lib/format";
import { minuteChange } from "@/lib/traffic";
import { rateLimiterApi, type ActiveKey } from "@/services/rateLimiterApi";

const RECENT_MS = 30_000;
const asPercent = (value: number) => formatPercent(value, 100);
const asCount = (value: number) => Math.round(value).toLocaleString();

const Dashboard = () => {
  const { realtimeMetrics, samples, activity, isConnected } = useApp();
  const [keys, setKeys] = useState<ActiveKey[]>([]);

  useKeyboardShortcuts(dashboardShortcuts);

  useEffect(() => {
    const loadKeys = async () => {
      try {
        setKeys((await rateLimiterApi.getActiveKeys()).keys);
      } catch (error) {
        console.error("Failed to load active keys:", error);
      }
    };
    void loadKeys();
    const interval = setInterval(loadKeys, 10_000);
    return () => clearInterval(interval);
  }, []);

  const latest = samples[samples.length - 1];
  const allowed = samples.reduce((sum, s) => sum + s.allowed, 0);
  const rejected = samples.reduce((sum, s) => sum + s.rejected, 0);
  const recent = activity.filter((entry) => latest && entry.at > latest.at - RECENT_MS);
  const limited = new Set(recent.filter((entry) => entry.rejected > 0).map((entry) => entry.key)).size;
  const requestsChange = minuteChange(samples, (s) => s.allowed + s.rejected);

  return (
    <>
      <PageHeader title="Dashboard" />
      {!isConnected && realtimeMetrics && (
        <p role="alert" className="rounded-2xl bg-card px-6 py-4 text-denied">
          Lost the connection to the server. These are the last known numbers.
        </p>
      )}

      <ExpiringKeys />

      <div className="grid gap-4 md:grid-cols-3">
        <StatCard
          label="Requests per second"
          value={<AnimatedNumber value={latest ? latest.allowed + latest.rejected : 0} format={formatRate} />}
          change={requestsChange}
          note="right now"
        />
        <StatCard
          label="Rejected"
          value={<AnimatedNumber value={(rejected / (allowed + rejected || 1)) * 100} format={asPercent} />}
          change={minuteChange(samples, (s) => s.rejected)}
          upIsBad
          note="of the last 5 minutes"
        />
        <StatCard
          label="Keys over the limit"
          value={<AnimatedNumber value={limited} format={asCount} />}
          note={`of ${keys.length.toLocaleString()} active keys`}
        />
      </div>

      <Section
        title="Traffic over time"
        actions={
          requestsChange !== null && (
            <span className="flex items-center gap-1.5 text-sm text-muted-foreground">
              <Delta change={requestsChange} /> vs the minute before
            </span>
          )
        }
      >
        <div className="mb-5 flex flex-wrap items-end justify-between gap-3">
          <p className="flex items-baseline gap-2.5">
            <span className="text-3xl font-semibold tabular-nums tracking-tight">
              <AnimatedNumber value={latest?.allowed ?? 0} format={formatRate} />
            </span>
            <span className="text-sm text-muted-foreground">allowed per second</span>
          </p>
          <TrafficLegend />
        </div>
        <TrafficChart samples={samples} />
      </Section>

      <div className="grid gap-4 xl:grid-cols-2">
        <KeysPanel keys={keys} recent={recent} />
        <RejectionPanel metrics={realtimeMetrics} />
        <KeysAtLimit metrics={realtimeMetrics?.keyMetrics ?? {}} keys={keys} />
        <ActivityFeed activity={activity} />
      </div>
    </>
  );
};

export default Dashboard;
