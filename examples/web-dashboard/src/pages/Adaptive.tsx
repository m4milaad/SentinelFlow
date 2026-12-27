import { useCallback, useEffect, useState } from "react";
import { toast } from "sonner";
import { Figures } from "@/components/Figures";
import { PageHeader } from "@/components/layout/PageHeader";
import { Section } from "@/components/Section";
import { StatCard } from "@/components/StatCard";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { Textarea } from "@/components/ui/textarea";
import { formatPercent } from "@/lib/format";
import { rateLimiterApi } from "@/services/rateLimiterApi";
import type { AdaptiveConfig, AdaptiveOverrideRequest, AdaptiveStatus, HealthReport } from "@/types/adaptive";

const modes = {
  STATIC: { name: "As configured", meaning: "Uses the limit from the configuration" },
  LEARNING: { name: "Learning", meaning: "Watches the traffic, does not change the limit yet" },
  ADAPTIVE: { name: "Adjusted", meaning: "The limit was raised or lowered by the rules" },
  OVERRIDE: { name: "Manual override", meaning: "You set the limit, the rules leave it alone" },
} as const;

const duration = (ms: number) =>
  ms < 60_000 ? `${Math.round(ms / 1000)} seconds` : `${Math.round(ms / 60_000)} min`;

const share = (value: number | null) => (value === null ? "Unknown" : formatPercent(value, 1));

const Adaptive = () => {
  const [loading, setLoading] = useState(true);
  const [failed, setFailed] = useState(false);
  const [config, setConfig] = useState<AdaptiveConfig | null>(null);
  const [adaptiveStatuses, setAdaptiveStatuses] = useState<AdaptiveStatus[]>([]);
  const [health, setHealth] = useState<HealthReport[]>([]);
  const [selectedKey, setSelectedKey] = useState<string | null>(null);
  const [overrideForm, setOverrideForm] = useState<AdaptiveOverrideRequest>({
    capacity: 100,
    refillRate: 10,
    reason: "",
  });

  const loadData = useCallback(async () => {
    try {
      const [configData, statusesData, healthData] = await Promise.all([
        rateLimiterApi.getAdaptiveConfig(),
        rateLimiterApi.getAdaptiveStatusForAllKeys(),
        rateLimiterApi.getHealthReports(),
      ]);
      setConfig(configData);
      setHealth(healthData);
      // Keys with a changed limit first
      const isStatic = (s: AdaptiveStatus) => Number(s.adaptiveStatus.mode === "STATIC");
      setAdaptiveStatuses(statusesData.sort((a, b) => isStatic(a) - isStatic(b) || a.key.localeCompare(b.key)));
      setFailed(false);
    } catch (error) {
      console.error("Failed to load adaptive data:", error);
      setFailed(true);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadData();
    // Auto-refresh every 30 seconds
    const interval = setInterval(loadData, 30000);
    return () => clearInterval(interval);
  }, [loadData]);

  const handleSetOverride = async (event: React.FormEvent) => {
    event.preventDefault();
    if (!selectedKey) return;
    
    try {
      await rateLimiterApi.setAdaptiveOverride(selectedKey, overrideForm);
      toast.success(`Override for ${selectedKey} set`);
      setSelectedKey(null);
      await loadData();
    } catch (error) {
      console.error("Failed to set override:", error);
      toast.error("The override was not set");
    }
  };

  const handleRemoveOverride = async (key: string) => {
    try {
      await rateLimiterApi.removeAdaptiveOverride(key);
      toast.success(`Override for ${key} removed`);
      await loadData();
    } catch (error) {
      console.error("Failed to remove override:", error);
      toast.error("The override was not removed");
    }
  };

  const openOverride = ({ key, currentLimits }: AdaptiveStatus) => {
    setOverrideForm({ ...currentLimits, reason: "" });
    setSelectedKey(key);
  };

  const count = (mode: string) => adaptiveStatuses.filter((s) => s.adaptiveStatus.mode === mode).length;

  return (
    <>
      <PageHeader
        title="Adaptive limits"
        description="The server can raise or lower limits by fixed rules, based on traffic and on what your services report about their load. You can also set a limit by hand here."
      />

      {loading && <p className="px-1 text-muted-foreground">Loading</p>}
      {failed && (
        <p role="alert" className="rounded-2xl bg-card px-6 py-4 text-denied">
          The server did not answer. Trying again every 30 seconds.
        </p>
      )}

      {config && (
        <>
          <div className="grid gap-4 md:grid-cols-3">
            <StatCard
              label="Automatic changes"
              value={config.enabled ? "On" : "Off"}
              note={config.enabled ? `checked every ${duration(config.evaluationIntervalMs)}` : "limits stay as configured"}
            />
            <StatCard label="Adjusted keys" value={count("ADAPTIVE")} note={`${count("LEARNING")} more learning`} />
            <StatCard label="Manual overrides" value={count("OVERRIDE")} note="until you remove them" />
          </div>

          <Section title="Keys">
            {adaptiveStatuses.length === 0 ? (
              <p className="text-sm text-muted-foreground">
                No active keys. A key shows up here with its first request.
              </p>
            ) : (
              <Table>
                <TableHeader>
                  <TableRow>
                    <TableHead>Key</TableHead>
                    <TableHead>Mode</TableHead>
                    <TableHead className="text-right">Capacity</TableHead>
                    <TableHead className="hidden text-right sm:table-cell">Per second</TableHead>
                    <TableHead className="hidden lg:table-cell">Why</TableHead>
                    <TableHead>
                      <span className="sr-only">Actions</span>
                    </TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {adaptiveStatuses.map((status) => {
                    const { mode, confidence, reasoning } = status.adaptiveStatus;
                    return (
                      <TableRow key={status.key}>
                        <TableCell className="min-w-28 break-all font-medium">{status.key}</TableCell>
                        <TableCell>
                          <Badge variant={mode === "OVERRIDE" ? "default" : "secondary"}>
                            {modes[mode]?.name ?? mode}
                          </Badge>
                        </TableCell>
                        <TableCell className="text-right">{status.currentLimits.capacity.toLocaleString()}</TableCell>
                        <TableCell className="hidden text-right sm:table-cell">{status.currentLimits.refillRate.toLocaleString()}</TableCell>
                        <TableCell className="hidden max-w-xs text-muted-foreground lg:table-cell">
                          {Object.values(reasoning ?? {}).join(". ")}
                          {mode === "ADAPTIVE" && ` (${Math.round(confidence * 100)}% sure)`}
                        </TableCell>
                        <TableCell className="py-1.5 text-right">
                          {mode === "OVERRIDE" ? (
                            <Button size="sm" variant="outline" onClick={() => handleRemoveOverride(status.key)}>
                              Remove override
                            </Button>
                          ) : (
                            <Button size="sm" variant="ghost" onClick={() => openOverride(status)}>
                              Override
                            </Button>
                          )}
                        </TableCell>
                      </TableRow>
                    );
                  })}
                </TableBody>
              </Table>
            )}
          </Section>

          {config.enabled && (
            <Section
              title="Your services"
              description="What they reported in the last minute. Limits go down for a service that is overloaded, and up only for one that says it has room."
            >
              {health.length === 0 ? (
                <p className="text-sm text-muted-foreground">
                  No service reports its health, so limits are never raised. Let your service send it to{" "}
                  <code>/api/ratelimit/adaptive/health</code> every 15 seconds.
                </p>
              ) : (
                <Table>
                  <TableHeader>
                    <TableRow>
                      <TableHead>Keys</TableHead>
                      <TableHead className="hidden sm:table-cell">Instance</TableHead>
                      <TableHead className="text-right">CPU</TableHead>
                      <TableHead className="text-right">Failed</TableHead>
                      <TableHead className="text-right">Slowest 5%</TableHead>
                    </TableRow>
                  </TableHeader>
                  <TableBody>
                    {health.map((report) => (
                      <TableRow key={`${report.keys} ${report.instance}`}>
                        <TableCell className="min-w-28 break-all font-medium">{report.keys}</TableCell>
                        <TableCell className="hidden sm:table-cell">{report.instance}</TableCell>
                        <TableCell className="text-right">{share(report.cpuUtilization)}</TableCell>
                        <TableCell className="text-right">{share(report.errorRate)}</TableCell>
                        <TableCell className="text-right">
                          {report.responseTimeP95Ms === null ? "Unknown" : `${Math.round(report.responseTimeP95Ms).toLocaleString()} ms`}
                        </TableCell>
                      </TableRow>
                    ))}
                  </TableBody>
                </Table>
              )}
            </Section>
          )}

          <div className="grid gap-4 lg:grid-cols-2">
            <Section title="Rules">
              <Figures
                items={[
                  { label: "Lowest capacity", value: config.minCapacity.toLocaleString() },
                  { label: "Highest capacity", value: config.maxCapacity.toLocaleString() },
                  { label: "Largest change", value: `${config.maxAdjustmentFactor}×` },
                  { label: "Needs to be", value: `${Math.round(config.minConfidenceThreshold * 100)}% sure` },
                ]}
              />
              {!config.enabled && (
                <p className="mt-5 text-sm text-muted-foreground">
                  To turn it on, set <code>ratelimiter.adaptive.enabled=true</code> on the server and restart it.
                </p>
              )}
            </Section>
            <Section title="What the modes mean">
              <dl className="grid gap-x-4 gap-y-2 text-sm sm:grid-cols-[auto_1fr]">
                {Object.values(modes).map(({ name, meaning }) => (
                  <div key={name} className="contents">
                    <dt>{name}</dt>
                    <dd className="text-muted-foreground">{meaning}</dd>
                  </div>
                ))}
              </dl>
            </Section>
          </div>
        </>
      )}

      <Dialog open={selectedKey !== null} onOpenChange={(open) => !open && setSelectedKey(null)}>
        <DialogContent>
          <DialogHeader>
            <DialogTitle>Override the limit for {selectedKey}</DialogTitle>
            <DialogDescription>It applies until you remove it, and comes before every other limit.</DialogDescription>
          </DialogHeader>
          <form onSubmit={handleSetOverride} className="space-y-5">
            <div className="grid grid-cols-2 gap-4">
              {(
                [
                  ["capacity", "Capacity"],
                  ["refillRate", "Refill per second"],
                ] as const
              ).map(([name, label]) => (
                <div key={name} className="space-y-2">
                  <Label htmlFor={name}>{label}</Label>
                  <Input
                    id={name}
                    type="number"
                    min={1}
                    required
                    value={overrideForm[name] || ""}
                    onChange={(e) => setOverrideForm({ ...overrideForm, [name]: e.target.valueAsNumber || 0 })}
                  />
                </div>
              ))}
            </div>
            <div className="space-y-2">
              <Label htmlFor="reason">Reason</Label>
              <Textarea
                id="reason"
                required
                placeholder="So others know why this key is different"
                value={overrideForm.reason}
                onChange={(e) => setOverrideForm({ ...overrideForm, reason: e.target.value })}
              />
            </div>
            <DialogFooter>
              <Button type="button" variant="outline" onClick={() => setSelectedKey(null)}>
                Cancel
              </Button>
              <Button type="submit">Set override</Button>
            </DialogFooter>
          </form>
        </DialogContent>
      </Dialog>
    </>
  );
};

export default Adaptive;
