import { useEffect, useState } from "react";
import { PageHeader } from "@/components/layout/PageHeader";
import { ReportExport } from "@/components/ReportExport";
import { ScheduledReports } from "@/components/ScheduledReports";
import { Section } from "@/components/Section";
import { SplitBar } from "@/components/SplitBar";
import { StatCard } from "@/components/StatCard";
import { TrafficChart, TrafficLegend } from "@/components/TrafficChart";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { ToggleGroup, ToggleGroupItem } from "@/components/ui/toggle-group";
import { algorithmName, formatPercent, formatRate } from "@/lib/format";
import { reportChanges, toSamples, warnings } from "@/lib/reports";
import { cn } from "@/lib/utils";
import { rateLimiterApi } from "@/services/rateLimiterApi";
import type { TrafficReport } from "@/types/management";

const HOUR = 3_600_000;
const DAY = 24 * HOUR;
const HISTORY_DAYS = 70; // Kept by the server

const presets = [
  { value: "hour", label: "Hour", length: HOUR },
  { value: "day", label: "Day", length: DAY },
  { value: "week", label: "Week", length: 7 * DAY },
  { value: "month", label: "Month", length: 30 * DAY },
];

const compact = (value: number) => value.toLocaleString(undefined, { notation: "compact", maximumFractionDigits: 1 });

/** Local time in the form that datetime-local inputs use */
const toInput = (at: number) => new Date(at - new Date(at).getTimezoneOffset() * 60_000).toISOString().slice(0, 16);

interface CustomPeriod {
  from: string;
  to: string;
}

const PeriodForm = ({ initial, onShow }: { initial: CustomPeriod; onShow: (period: CustomPeriod) => void }) => {
  const [{ from, to }, setPeriod] = useState(initial);
  const [now] = useState(Date.now);
  const wrongOrder = from >= to;
  return (
    <form
      className="flex flex-wrap items-end gap-4 rounded-2xl bg-card p-5 sm:p-6"
      aria-label="Custom period"
      onSubmit={(e) => {
        e.preventDefault();
        if (!wrongOrder) onShow({ from, to });
      }}
    >
      <div className="space-y-2">
        <Label htmlFor="from">From</Label>
        <Input
          id="from"
          type="datetime-local"
          required
          min={toInput(now - HISTORY_DAYS * DAY + HOUR)}
          max={toInput(now)}
          value={from}
          onChange={(e) => setPeriod({ from: e.target.value, to })}
        />
      </div>
      <div className="space-y-2">
        <Label htmlFor="to">To</Label>
        <Input id="to" type="datetime-local" required value={to} onChange={(e) => setPeriod({ from, to: e.target.value })} />
      </div>
      <Button type="submit" disabled={wrongOrder}>Show period</Button>
      <p className="w-full text-sm text-muted-foreground" role="status">
        {wrongOrder ? "The start must be before the end." : `The server keeps ${HISTORY_DAYS} days.`}
      </p>
    </form>
  );
};

const Report = ({ report }: { report: TrafficReport }) => {
  const samples = toSamples(report.points);
  const perPoint = samples.length > 1 ? samples[1].at - samples[0].at : HOUR;
  const span = Date.parse(report.to) - Date.parse(report.from);
  const formatAt = (at: number) =>
    new Date(at).toLocaleString(undefined, {
      ...(span > DAY + HOUR && { month: "short", day: "numeric" }),
      ...(perPoint < DAY && { hour: "numeric", minute: "2-digit" }),
    });

  const { allowed, rejected } = report.totals;
  const requests = allowed + rejected;
  const changes = reportChanges(report);
  const peak = Math.max(...samples.map((s) => s.allowed + s.rejected));
  const problems = warnings(report);

  return (
    <>
      <div className="grid gap-4 md:grid-cols-3">
        <StatCard
          label="Requests"
          value={compact(requests)}
          change={changes.requests}
          note={changes.requests !== null && "vs the period before"}
        />
        <StatCard
          label="Rejected"
          value={formatPercent(rejected, requests)}
          change={changes.rejected}
          upIsBad
          note={changes.rejected !== null && "vs the period before"}
        />
        <StatCard label="Busiest moment" value={formatRate(peak)} note="requests per second" />
      </div>

      {requests === 0 ? (
        <Section title="Requests per second">
          <p className="text-sm text-muted-foreground">
            No requests in this period. Counting starts with the first rate limit check, load tests are left out.
          </p>
        </Section>
      ) : (
        <>
          <Section title="Requests per second" actions={<TrafficLegend />}>
            <TrafficChart samples={samples} formatAt={formatAt} height={300} />
          </Section>

          <div className="grid gap-4 xl:grid-cols-2">
            <Section title="Algorithms">
              <Table>
                <TableHeader>
                  <TableRow>
                    <TableHead>Algorithm</TableHead>
                    <TableHead className="text-right">Requests</TableHead>
                    <TableHead className="text-right">Rejected</TableHead>
                    <TableHead className="text-right">Average time</TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {report.algorithms.map((row) => (
                    <TableRow key={row.algorithm}>
                      <TableCell className="font-medium">{algorithmName(row.algorithm)}</TableCell>
                      <TableCell className="text-right">{compact(row.allowed + row.rejected)}</TableCell>
                      <TableCell className="text-right">{formatPercent(row.rejected, row.allowed + row.rejected)}</TableCell>
                      <TableCell className="text-right">
                        {row.averageMs.toLocaleString(undefined, { maximumFractionDigits: 2 })} ms
                      </TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </Section>

            <Section title="Needs attention" description="Keys that lose at least a fifth of their requests.">
              {problems.length === 0 ? (
                <p className="text-sm text-muted-foreground">Nothing. All busy keys get most of their requests through.</p>
              ) : (
                <ul className="divide-y">
                  {problems.map((problem) => (
                    <li key={problem.key} className="flex items-baseline gap-3 py-3 text-sm">
                      <span
                        className={cn("h-2 w-2 shrink-0 rounded-full", problem.share >= 0.5 ? "bg-denied" : "bg-caution")}
                        aria-hidden="true"
                      />
                      <span className="min-w-0 flex-1 break-all font-medium">{problem.key}</span>
                      <span className="shrink-0 text-muted-foreground">
                        {compact(problem.rejected)} rejected, {formatPercent(problem.share, 1)}
                      </span>
                    </li>
                  ))}
                </ul>
              )}
            </Section>
          </div>

          <Section title="Busiest keys">
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead>Key</TableHead>
                  <TableHead className="hidden sm:table-cell">Algorithm</TableHead>
                  <TableHead className="hidden w-1/3 md:table-cell">Allowed and rejected</TableHead>
                  <TableHead className="text-right">Requests</TableHead>
                  <TableHead className="text-right">Rejected</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {report.keys.slice(0, 15).map((row) => (
                  <TableRow key={row.key ?? "\0other"}>
                    <TableCell className="break-all font-medium">
                      {row.key ?? <span className="text-muted-foreground">All other keys</span>}
                    </TableCell>
                    <TableCell className="hidden sm:table-cell">{algorithmName(row.algorithm)}</TableCell>
                    <TableCell className="hidden md:table-cell">
                      <SplitBar allowed={row.allowed} rejected={row.rejected} />
                    </TableCell>
                    <TableCell className="text-right">{compact(row.allowed + row.rejected)}</TableCell>
                    <TableCell className="text-right">{formatPercent(row.rejected, row.allowed + row.rejected)}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </Section>
        </>
      )}
    </>
  );
};

const Analytics = () => {
  const [range, setRange] = useState("day");
  const [custom, setCustom] = useState<CustomPeriod | null>(null);
  const [report, setReport] = useState<TrafficReport | null>(null);
  const [problem, setProblem] = useState<string | null>(null);

  useEffect(() => {
    if (range === "custom" && !custom) return;
    let current = true;
    const load = async () => {
      const preset = presets.find(({ value }) => value === range);
      const now = Date.now();
      const [from, to] = preset
        ? [new Date(now - preset.length), new Date(now)]
        : [new Date(custom!.from), new Date(custom!.to)];
      try {
        const loaded = await rateLimiterApi.getReport(from, to);
        if (!current) return; // Another period was chosen meanwhile
        setReport(loaded);
        setProblem(null);
      } catch (error) {
        console.error("Failed to load the analytics:", error);
        if (current) setProblem(error instanceof Error ? error.message : "The server did not answer");
      }
    };
    load();
    const interval = setInterval(load, 30_000);
    return () => {
      current = false;
      clearInterval(interval);
    };
  }, [range, custom]);

  return (
    <>
      <PageHeader
        title="Analytics"
        description="How traffic and rejections develop over a longer time. Updated every 30 seconds."
        actions={
          <>
            <ToggleGroup
              type="single"
              value={range}
              onValueChange={(value) => value && setRange(value)}
              aria-label="Period"
              className="rounded-xl bg-card p-1"
            >
              {[...presets, { value: "custom", label: "Custom" }].map(({ value, label }) => (
                <ToggleGroupItem key={value} value={value} size="sm" className="rounded-lg px-3">
                  {label}
                </ToggleGroupItem>
              ))}
            </ToggleGroup>
            {report && <ReportExport report={report} />}
          </>
        }
      />

      {range === "custom" && (
        <PeriodForm
          initial={custom ?? { from: toInput(Date.now() - 3 * DAY), to: toInput(Date.now()) }}
          onShow={setCustom}
        />
      )}
      {problem && (
        <p role="alert" className="rounded-2xl border border-caution/40 px-5 py-3.5 text-sm">
          The numbers for this period could not be loaded. {problem}.
        </p>
      )}
      {report ? <Report report={report} /> : !problem && <p className="text-muted-foreground">Loading numbers</p>}
      <ScheduledReports />
    </>
  );
};

export default Analytics;
