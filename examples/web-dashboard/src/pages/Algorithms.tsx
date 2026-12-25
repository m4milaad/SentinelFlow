import { useEffect, useRef, useState } from "react";
import { Info, Play, Square } from "lucide-react";
import { AlgorithmInfoModal } from "@/components/AlgorithmInfoModal";
import { TrafficChart, TrafficLegend } from "@/components/TrafficChart";
import { PageHeader } from "@/components/layout/PageHeader";
import { Section } from "@/components/Section";
import { Button } from "@/components/ui/button";
import { Checkbox } from "@/components/ui/checkbox";
import { Label } from "@/components/ui/label";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Slider } from "@/components/ui/slider";
import { algorithmName, formatPercent } from "@/lib/format";
import type { Sample } from "@/lib/traffic";
import type { AlgorithmConfig, AlgorithmType, TrafficPattern } from "@/types/algorithms";
import { AlgorithmSimulator, generateTrafficPattern } from "@/utils/algorithmSimulator";

const algorithms: { type: AlgorithmType; description: string }[] = [
  { type: "token-bucket", description: "Lets a burst through, then the refill rate" },
  { type: "leaky-bucket", description: "Fills up with a burst, drains at a steady rate" },
  { type: "sliding-window", description: "Counts requests in the time just passed" },
  { type: "fixed-window", description: "Counts from zero in every new window" },
];

const settings: { name: keyof AlgorithmConfig; label: string; unit: string; max: number }[] = [
  { name: "capacity", label: "Capacity", unit: "requests", max: 100 },
  { name: "refillRate", label: "Refill, for the buckets", unit: "per second", max: 50 },
  { name: "timeWindow", label: "Length, for the windows", unit: "seconds", max: 60 },
];

const SECONDS_SHOWN = 60;

interface Run {
  samples: Sample[];
  allowed: number;
  rejected: number;
  reason?: string;
}

type Runs = Partial<Record<AlgorithmType, Run>>;

const Algorithms = () => {
  const [selected, setSelected] = useState<AlgorithmType[]>(["token-bucket", "fixed-window"]);
  const [config, setConfig] = useState<AlgorithmConfig>({ capacity: 20, refillRate: 2, timeWindow: 10 });
  const [pattern, setPattern] = useState<TrafficPattern>("spike");
  const [speed, setSpeed] = useState("4");
  const [running, setRunning] = useState(false);
  const [runs, setRuns] = useState<Runs>({});
  const [infoFor, setInfoFor] = useState<AlgorithmType | null>(null);
  const second = useRef(0);

  // Another setting or algorithm starts the comparison from the beginning, so all see the same traffic
  useEffect(() => {
    if (!running) return;
    setRuns({});
    second.current = 0;

    const simulator = new AlgorithmSimulator(config);
    simulator.initialize(selected);

    const interval = setInterval(() => {
      const at = ++second.current;
      const requests = generateTrafficPattern(pattern, at);
      const step = selected.map((algorithm) => {
        const results = Array.from({ length: requests }, () => simulator.processRequest(algorithm, at * 1000));
        const allowed = results.filter((r) => r.allowed).length;
        return { algorithm, allowed, rejected: requests - allowed, reason: results[results.length - 1]?.reason };
      });

      setRuns((prev) =>
        Object.fromEntries(
          step.map(({ algorithm, allowed, rejected, reason }) => {
            const run = prev[algorithm] ?? { samples: [], allowed: 0, rejected: 0 };
            return [
              algorithm,
              {
                samples: [...run.samples, { at, allowed, rejected }].slice(-SECONDS_SHOWN),
                allowed: run.allowed + allowed,
                rejected: run.rejected + rejected,
                reason,
              },
            ];
          }),
        ),
      );
    }, 1000 / Number(speed));

    return () => clearInterval(interval);
  }, [running, selected, config, pattern, speed]);

  const shown = algorithms.filter(({ type }) => selected.includes(type));
  const max = Math.max(
    5,
    ...shown.flatMap(({ type }) => runs[type]?.samples ?? []).map((s) => Math.max(s.allowed, s.rejected)),
  );

  return (
    <>
      <PageHeader
        title="Algorithms"
        description="Send the same traffic through several algorithms and compare what each lets through. This is a simulation in your browser."
      />

      <div className="grid items-start gap-4 xl:grid-cols-[20rem_minmax(0,1fr)]">
        <Section title="Simulation">
          <div className="space-y-6">
            <fieldset className="space-y-4">
              <legend className="sr-only">Algorithms</legend>
              {algorithms.map(({ type, description }) => (
                <div key={type} className="flex items-start gap-3">
                  <Checkbox
                    id={type}
                    className="mt-0.5"
                    checked={selected.includes(type)}
                    onCheckedChange={(checked) =>
                      setSelected((prev) => (checked ? [...prev, type] : prev.filter((a) => a !== type)))
                    }
                  />
                  <Label htmlFor={type} className="flex-1 leading-snug">
                    {algorithmName(type)}
                    <span className="mt-0.5 block font-normal text-muted-foreground">{description}</span>
                  </Label>
                  <Button
                    variant="ghost"
                    size="icon"
                    className="-mt-1.5 h-8 w-8 text-muted-foreground"
                    aria-label={`How ${algorithmName(type)} works`}
                    onClick={() => setInfoFor(type)}
                  >
                    <Info aria-hidden="true" />
                  </Button>
                </div>
              ))}
            </fieldset>

            {settings.map(({ name, label, unit, max: most }) => (
              <div key={name} className="space-y-3">
                <div className="flex justify-between gap-2 text-sm">
                  <span id={`${name}-label`}>{label}</span>
                  <span className="tabular-nums text-muted-foreground">
                    {config[name]} {unit}
                  </span>
                </div>
                <Slider
                  aria-labelledby={`${name}-label`}
                  value={[config[name]]}
                  min={1}
                  max={most}
                  onValueChange={([value]) => setConfig((prev) => ({ ...prev, [name]: value }))}
                />
              </div>
            ))}

            <div className="grid grid-cols-2 gap-3">
              <div className="space-y-2">
                <Label htmlFor="pattern">Traffic</Label>
                <Select value={pattern} onValueChange={(value) => setPattern(value as TrafficPattern)}>
                  <SelectTrigger id="pattern">
                    <SelectValue />
                  </SelectTrigger>
                  <SelectContent>
                    <SelectItem value="steady">Steady</SelectItem>
                    <SelectItem value="bursty">Random bursts</SelectItem>
                    <SelectItem value="spike">Big spikes</SelectItem>
                  </SelectContent>
                </Select>
              </div>
              <div className="space-y-2">
                <Label htmlFor="speed">Speed</Label>
                <Select value={speed} onValueChange={setSpeed}>
                  <SelectTrigger id="speed">
                    <SelectValue />
                  </SelectTrigger>
                  <SelectContent>
                    {["1", "4", "10"].map((value) => (
                      <SelectItem key={value} value={value}>
                        {value}×
                      </SelectItem>
                    ))}
                  </SelectContent>
                </Select>
              </div>
            </div>

            <Button
              className="w-full"
              variant={running ? "outline" : "default"}
              disabled={selected.length === 0}
              onClick={() => setRunning(!running)}
            >
              {running ? <Square aria-hidden="true" /> : <Play aria-hidden="true" />}
              {running ? "Stop simulation" : "Start simulation"}
            </Button>
          </div>
        </Section>

        <div className="min-w-0 space-y-4">
          {shown.length === 0 && (
            <p className="rounded-2xl bg-card p-6 text-muted-foreground">Choose at least one algorithm to compare.</p>
          )}
          {shown.map(({ type }) => {
            const run = runs[type];
            return (
              <Section key={type} title={algorithmName(type)} actions={<TrafficLegend />}>
                <p className="mb-4 flex flex-wrap items-baseline gap-x-2.5">
                  <span className="text-3xl font-semibold tabular-nums tracking-tight">
                    {run ? formatPercent(run.allowed, run.allowed + run.rejected) : "0%"}
                  </span>
                  <span className="text-sm text-muted-foreground">
                    {run
                      ? `got through, ${run.allowed.toLocaleString()} of ${(run.allowed + run.rejected).toLocaleString()} requests`
                      : "Start the simulation to see what gets through"}
                  </span>
                </p>
                {run && (
                  <>
                    <TrafficChart samples={run.samples} height={180} max={max} formatAt={(at) => `${at} s`} />
                    <p className="mt-2 min-h-10 text-sm text-muted-foreground">{run.reason}</p>
                  </>
                )}
              </Section>
            );
          })}
        </div>
      </div>

      <AlgorithmInfoModal
        algorithm={infoFor}
        open={infoFor !== null}
        onOpenChange={(open) => !open && setInfoFor(null)}
      />
    </>
  );
};

export default Algorithms;
