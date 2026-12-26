import { useCallback, useEffect, useState } from "react";
import { Download, Square } from "lucide-react";
import { toast } from "sonner";
import { Figures } from "@/components/Figures";
import { LoadTestForm } from "@/components/LoadTestForm";
import { TrafficChart, TrafficLegend } from "@/components/TrafficChart";
import { PageHeader } from "@/components/layout/PageHeader";
import { Section } from "@/components/Section";
import { Button } from "@/components/ui/button";
import { Progress } from "@/components/ui/progress";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { downloadCsv } from "@/lib/csv";
import { algorithmName, formatPercent, formatRate } from "@/lib/format";
import { headersToText, patterns } from "@/lib/loadTests";
import { rateLimiterApi } from "@/services/rateLimiterApi";
import type { LoadTestSettings, LoadTestState } from "@/types/management";

const milliseconds = (value: number) => `${value.toLocaleString(undefined, { maximumFractionDigits: 1 })} ms`;
const sent = (test: LoadTestState) => test.allowed + test.rejected + test.failed;
const secondsOf = (test: LoadTestState) =>
  Math.max(0, (Date.parse(test.updatedAt) - Date.parse(test.startedAt)) / 1000);

const exportResults = (results: LoadTestState[]) =>
  downloadCsv("load-tests.csv", [
    ["started", "status", "keyPrefix", "pattern", "rate", "seconds", "clients", "tokens", "timeoutMs", "algorithm",
      "headers", "allowed", "rejected", "failed", "averageMs", "p50Ms", "p95Ms", "p99Ms"],
    ...results.map(({ settings: s, latency: l, ...r }) => [
      r.startedAt, r.status, s.keyPrefix, s.pattern, s.rate, s.seconds, s.clients, s.tokens, s.timeoutMs,
      s.algorithm ?? "configured", headersToText(s.headers ?? {}), r.allowed, r.rejected, r.failed,
      l?.average ?? null, l?.p50 ?? null, l?.p95 ?? null, l?.p99 ?? null,
    ]),
  ]);

const LoadTesting = () => {
  const [test, setTest] = useState<LoadTestState | null>(null);
  const [results, setResults] = useState<LoadTestState[]>([]);
  const [stopping, setStopping] = useState(false);
  const running = test?.status === "RUNNING";

  const loadResults = useCallback(async () => {
    try {
      setResults(await rateLimiterApi.getLoadTestResults());
    } catch (error) {
      console.error("Failed to load the earlier tests:", error);
    }
  }, []);

  // Also picks up a test that was started before a reload or by someone else
  useEffect(() => {
    rateLimiterApi
      .getLoadTest()
      .then((state) => state && setTest(state))
      .catch((error) => console.error("Failed to load the test:", error));
    void loadResults();
  }, [loadResults]);

  useEffect(() => {
    if (!running) return;
    const interval = setInterval(async () => {
      try {
        const state = await rateLimiterApi.getLoadTest();
        if (!state) return;
        setTest(state);
        if (state.status !== "RUNNING") {
          setStopping(false);
          toast.success(state.status === "STOPPED" ? "Load test stopped" : "Load test finished");
          void loadResults();
        }
      } catch (error) {
        console.error("Failed to read the running test:", error);
      }
    }, 1000);
    return () => clearInterval(interval);
  }, [running, loadResults]);

  const start = async (settings: LoadTestSettings) => {
    try {
      setTest(await rateLimiterApi.startLoadTest(settings));
      setStopping(false);
    } catch (error) {
      console.error("Failed to start the load test:", error);
      toast.error("The load test did not start", { description: error instanceof Error ? error.message : undefined });
    }
  };

  const stop = async () => {
    if (!test) return;
    setStopping(true);
    try {
      await rateLimiterApi.stopLoadTest(test.id);
    } catch (error) {
      console.error("Failed to stop the load test:", error);
      toast.error("The load test was not stopped", { description: error instanceof Error ? error.message : undefined });
      setStopping(false);
    }
  };

  // The last second is never complete and would show as a drop
  const samples = (test?.perSecond.slice(0, -1) ?? []).map((second) => ({
    at: Date.parse(second.at),
    allowed: second.allowed,
    rejected: second.rejected,
  }));

  return (
    <>
      <PageHeader
        title="Load testing"
        description="The server sends itself real requests, so you can see how a limit holds up before real callers do."
      />

      <div className="grid items-start gap-4 xl:grid-cols-[22rem_minmax(0,1fr)]">
        <LoadTestForm running={running} onStart={start} />

        <section className="rounded-2xl bg-card" aria-label="Result">
          <div className="p-5 sm:p-6">
            <div className="flex flex-wrap items-start justify-between gap-4">
              <div aria-live="polite">
                <h2 className="break-words text-2xl font-semibold tracking-tight">
                  {!test
                    ? "No test yet"
                    : running
                      ? `Testing ${test.settings.keyPrefix}`
                      : sent(test) === 0
                        ? "Stopped before a request was answered"
                        : `${formatPercent(test.allowed, sent(test))} of the requests got through`}
                </h2>
                <p className="mt-2 max-w-[60ch] text-sm text-muted-foreground">
                  {!test
                    ? "Start one to see how many requests get through and how many are rejected."
                    : `${test.status === "STOPPED" ? "Stopped early. " : ""}${patterns[test.settings.pattern].name}, up to ${test.settings.rate.toLocaleString()} per second with ${test.settings.clients} clients, ${
                        test.settings.algorithm ? algorithmName(test.settings.algorithm) : "configured algorithm"
                      }.`}
                </p>
              </div>
              {running && (
                <Button variant="outline" onClick={stop} disabled={stopping}>
                  <Square aria-hidden="true" />
                  {stopping ? "Stopping" : "Stop test"}
                </Button>
              )}
            </div>
            {test && (
              <Figures
                className="mt-6"
                items={[
                  { label: "Allowed", value: test.allowed.toLocaleString() },
                  { label: "Rejected", value: test.rejected.toLocaleString() },
                  { label: "Failed", value: test.failed.toLocaleString() },
                  { label: "Sent per second", value: formatRate(sent(test) / Math.max(1, secondsOf(test))) },
                  ...(test.latency
                    ? [
                        { label: "Half answered within", value: milliseconds(test.latency.p50) },
                        { label: "95% within", value: milliseconds(test.latency.p95) },
                        { label: "99% within", value: milliseconds(test.latency.p99) },
                      ]
                    : []),
                ]}
              />
            )}
            {test?.lastError && (
              <p className="mt-5 text-sm">
                <span className="font-medium text-caution">Why requests failed:</span> {test.lastError}
              </p>
            )}
          </div>
          {running && (
            <div className="px-5 pb-6 sm:px-6">
              <Progress
                value={Math.min(100, (secondsOf(test) / test.settings.seconds) * 100)}
                className="h-2"
                aria-label="Test progress"
              />
              <p className="mt-2 text-sm tabular-nums">
                {Math.min(test.settings.seconds, Math.floor(secondsOf(test)))} of {test.settings.seconds} seconds
              </p>
            </div>
          )}
          {samples.length > 1 && (
            <div className="px-5 pb-5 sm:px-6">
              <TrafficLegend />
              <div className="mt-4">
                <TrafficChart samples={samples} />
              </div>
            </div>
          )}
        </section>
      </div>

      {results.length > 0 && (
        <Section
          title="Earlier tests"
          description="The server keeps the last 30."
          actions={
            <Button variant="outline" onClick={() => exportResults(results)}>
              <Download aria-hidden="true" />
              Export CSV
            </Button>
          }
        >
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Key prefix</TableHead>
                <TableHead className="hidden sm:table-cell">Settings</TableHead>
                <TableHead className="text-right">Allowed</TableHead>
                <TableHead className="text-right">Rejected</TableHead>
                <TableHead className="hidden text-right md:table-cell">95% within</TableHead>
                <TableHead className="hidden text-right sm:table-cell">Started</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {results.map((result) => (
                <TableRow key={result.id}>
                  <TableCell className="break-all font-medium">{result.settings.keyPrefix}</TableCell>
                  <TableCell className="hidden text-muted-foreground sm:table-cell">
                    {patterns[result.settings.pattern].name}, {result.settings.rate} per second for {result.settings.seconds}{" "}
                    seconds{result.status === "STOPPED" && ", stopped early"}
                  </TableCell>
                  <TableCell className="text-right">{result.allowed.toLocaleString()}</TableCell>
                  <TableCell className="text-right">{result.rejected.toLocaleString()}</TableCell>
                  <TableCell className="hidden text-right md:table-cell">
                    {result.latency && milliseconds(result.latency.p95)}
                  </TableCell>
                  <TableCell className="hidden text-right text-muted-foreground sm:table-cell">
                    {new Date(result.startedAt).toLocaleString(undefined, { dateStyle: "short", timeStyle: "short" })}
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </Section>
      )}
    </>
  );
};

export default LoadTesting;
