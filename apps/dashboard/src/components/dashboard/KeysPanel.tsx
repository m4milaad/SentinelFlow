import { useEffect, useState } from "react";
import { Section } from "@/components/Section";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { shades } from "@/lib/chart";
import { algorithmName } from "@/lib/format";
import { cn } from "@/lib/utils";
import type { KeyActivity } from "@/lib/traffic";
import { rateLimiterApi, type ActiveKey } from "@/services/rateLimiterApi";
import type { AdaptiveStatus } from "@/types/adaptive";

interface Part {
  label: string;
  count: number;
  color?: string;
}

const Parts = ({ parts }: { parts: Part[] }) => (
  <>
    <div className="mb-5 flex h-1.5 gap-1" aria-hidden="true">
      {parts.map(
        ({ label, count, color }, i) =>
          count > 0 && (
            <div key={label} className="rounded-full" style={{ flexGrow: count, backgroundColor: color ?? shades[i] }} />
          ),
      )}
    </div>
    <dl className="grid grid-cols-2 gap-3">
      {parts.map(({ label, count, color }, i) => (
        <div key={label} className={cn("rounded-xl border p-4", parts.length === 3 && i === 2 && "col-span-2")}>
          <div className="mb-3 h-1 w-8 rounded-full" style={{ backgroundColor: color ?? shades[i] }} aria-hidden="true" />
          <dt className="text-sm text-muted-foreground">{label}</dt>
          <dd className="mt-1 text-xl font-semibold">
            {count.toLocaleString()}{" "}
            <span className="text-sm font-normal text-muted-foreground">{count === 1 ? "key" : "keys"}</span>
          </dd>
        </div>
      ))}
    </dl>
  </>
);

interface KeysPanelProps {
  keys: ActiveKey[];
  /** What the keys did in the last seconds */
  recent: KeyActivity[];
}

export const KeysPanel = ({ keys, recent }: KeysPanelProps) => {
  const [adaptive, setAdaptive] = useState<AdaptiveStatus[]>([]);

  useEffect(() => {
    // Nothing to show when the server does not answer; the page itself says that it is gone
    const load = async () => setAdaptive(await rateLimiterApi.getAdaptiveStatusForAllKeys().catch(() => []));
    void load();
    const interval = setInterval(load, 30_000);
    return () => clearInterval(interval);
  }, []);

  const seen = new Set(recent.map((entry) => entry.key));
  const limited = new Set(recent.filter((entry) => entry.rejected > 0).map((entry) => entry.key));
  const status = [
    { label: "Within the limit", count: seen.size - limited.size },
    { label: "Over the limit", count: limited.size, color: "hsl(var(--denied))" },
    { label: "Quiet", count: keys.filter(({ key }) => !seen.has(key)).length },
  ];
  const algorithms = ["TOKEN_BUCKET", "SLIDING_WINDOW", "FIXED_WINDOW", "LEAKY_BUCKET"].map((algorithm) => ({
    label: algorithmName(algorithm),
    count: keys.filter((key) => key.algorithm === algorithm).length,
  }));
  const mode = (name: string) => adaptive.filter((entry) => entry.adaptiveStatus.mode === name).length;
  const limits = [
    { label: "As configured", count: mode("STATIC") },
    { label: "Learning", count: mode("LEARNING") },
    { label: "Adjusted", count: mode("ADAPTIVE") },
    { label: "Manual override", count: mode("OVERRIDE") },
  ];

  const tabClass =
    "rounded-none border-b-2 border-transparent px-2 pb-3 data-[state=active]:border-foreground data-[state=active]:bg-transparent data-[state=active]:shadow-none";

  return (
    <Section title="Active keys">
      <Tabs defaultValue="status">
        <TabsList className="mb-5 grid h-auto w-full grid-cols-3 rounded-none bg-transparent p-0">
          <TabsTrigger value="status" className={tabClass}>
            Status
          </TabsTrigger>
          <TabsTrigger value="algorithms" className={tabClass}>
            Algorithms
          </TabsTrigger>
          <TabsTrigger value="limits" className={tabClass}>
            Limits
          </TabsTrigger>
        </TabsList>
        <TabsContent value="status">
          <Parts parts={status} />
        </TabsContent>
        <TabsContent value="algorithms">
          <Parts parts={algorithms} />
        </TabsContent>
        <TabsContent value="limits">
          <Parts parts={limits} />
        </TabsContent>
      </Tabs>
    </Section>
  );
};
